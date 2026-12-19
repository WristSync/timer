package com.dev.wristsynctimer.shared.timer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Coordinates looping alarm audio (`AudioAttributes.USAGE_ALARM`), vibration, audio focus, and a
 * partial `WakeLock` for `RingingService` in both `:app` and `:wear`.
 *
 * Calling [startOrReplaceRinging] immediately stops any currently playing sound so a newly expired
 * timer cleanly replaces the previous alert.
 */
class RingingAudioController(
    context: Context,
    private val customSoundDao: CustomSoundDao,
    private val soundFileStore: SoundFileStore,
) {
    private val applicationContext: Context = context.applicationContext
    private val audioManager: AudioManager? =
        applicationContext.getSystemService(AudioManager::class.java)
    private val powerManager: PowerManager? =
        applicationContext.getSystemService(PowerManager::class.java)
    private val vibrator: Vibrator? = resolveVibrator(applicationContext)

    private val alarmAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val wakeLock: PowerManager.WakeLock? = powerManager?.newWakeLock(
        PowerManager.PARTIAL_WAKE_LOCK,
        "${applicationContext.packageName}:RingingWakeLock",
    )?.apply {
        setReferenceCounted(false)
    }

    private val stateLock = Any()
    private var sessionToken: Long = 0L
    private var activeMediaPlayer: MediaPlayer? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var isVibrating: Boolean = false

    val isPlaying: Boolean
        get() = synchronized(stateLock) {
            try {
                activeMediaPlayer?.isPlaying == true
            } catch (_: IllegalStateException) {
                false
            }
        }

    suspend fun startOrReplaceRinging(soundId: String?) {
        val token = synchronized(stateLock) {
            val nextToken = sessionToken + 1L
            sessionToken = nextToken
            stopAndReleasePlayerLocked()
            acquireWakeLockLocked()
            startVibrationLocked()
            requestAudioFocusLocked()
            nextToken
        }

        val preparedPlayer = withContext(Dispatchers.IO) {
            val customFile = resolveCustomSoundFile(soundId)
            val player = prepareCustomOrDefaultPlayer(customFile) ?: return@withContext null
            if (!isActive) {
                player.releaseSafely()
                return@withContext null
            }
            player
        }

        if (preparedPlayer == null) {
            return
        }

        val callerActive = currentCoroutineContext().isActive
        var started = false
        synchronized(stateLock) {
            if (callerActive && token == sessionToken) {
                try {
                    activeMediaPlayer = preparedPlayer
                    preparedPlayer.start()
                    started = true
                } catch (_: IllegalStateException) {
                    activeMediaPlayer = null
                }
            }
        }

        if (!started) {
            preparedPlayer.releaseSafely()
        }
    }

    fun stopAll() {
        synchronized(stateLock) {
            sessionToken += 1L
            stopAndReleasePlayerLocked()
            abandonAudioFocusLocked()
            stopVibrationLocked()
            releaseWakeLockLocked()
        }
    }

    private suspend fun resolveCustomSoundFile(soundId: String?): File? {
        if (soundId.isNullOrBlank()) return null
        val soundEntity = customSoundDao.getById(soundId)
        return soundFileStore.resolveExistingFile(soundEntity?.localFileName)
            ?: soundFileStore.resolveExistingFileForSoundId(soundId)
    }

    private fun prepareCustomOrDefaultPlayer(customFile: File?): MediaPlayer? {
        if (customFile != null) {
            prepareFromFile(customFile)?.let { return it }
        }
        val fallbackUri = resolveDefaultAlarmUri() ?: return null
        return prepareFromUri(fallbackUri)
    }

    private fun prepareFromFile(file: File): MediaPlayer? {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(alarmAudioAttributes)
            FileInputStream(file).use { input ->
                player.setDataSource(input.fd)
            }
            player.isLooping = true
            player.prepare()
            player
        } catch (_: Exception) {
            player.releaseSafely()
            null
        }
    }

    private fun prepareFromUri(uri: Uri): MediaPlayer? {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(alarmAudioAttributes)
            player.setDataSource(applicationContext, uri)
            player.isLooping = true
            player.prepare()
            player
        } catch (_: Exception) {
            player.releaseSafely()
            null
        }
    }

    private fun resolveDefaultAlarmUri(): Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    private fun acquireWakeLockLocked() {
        val lock = wakeLock ?: return
        lock.acquire(WAKE_LOCK_TIMEOUT_MS)
    }

    private fun releaseWakeLockLocked() {
        val lock = wakeLock ?: return
        if (lock.isHeld) {
            lock.release()
        }
    }

    private fun requestAudioFocusLocked() {
        val manager = audioManager ?: return
        if (audioFocusRequest != null) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(alarmAudioAttributes)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .build()
        audioFocusRequest = request
        manager.requestAudioFocus(request)
    }

    private fun abandonAudioFocusLocked() {
        val manager = audioManager ?: return
        val request = audioFocusRequest ?: return
        audioFocusRequest = null
        manager.abandonAudioFocusRequest(request)
    }

    private fun startVibrationLocked() {
        val currentVibrator = vibrator ?: return
        if (!currentVibrator.hasVibrator() || isVibrating) return

        val effect = VibrationEffect.createWaveform(VIBRATION_PATTERN_MS, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attributes = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_ALARM)
                .build()
            currentVibrator.vibrate(effect, attributes)
        } else {
            @Suppress("DEPRECATION")
            currentVibrator.vibrate(effect, alarmAudioAttributes)
        }
        isVibrating = true
    }

    private fun stopVibrationLocked() {
        if (!isVibrating) return
        vibrator?.cancel()
        isVibrating = false
    }

    private fun stopAndReleasePlayerLocked() {
        val player = activeMediaPlayer ?: return
        activeMediaPlayer = null
        try {
            if (player.isPlaying) {
                player.stop()
            }
        } catch (_: IllegalStateException) {
            // Player was already stopped or in an error state.
        } finally {
            player.releaseSafely()
        }
    }

    private fun MediaPlayer.releaseSafely() {
        try {
            reset()
        } catch (_: IllegalStateException) {
            // Ignore reset failures on already-released players.
        }
        try {
            release()
        } catch (_: IllegalStateException) {
            // Ignore release failures on already-released players.
        }
    }

    private companion object {
        const val WAKE_LOCK_TIMEOUT_MS: Long = 60L * 60L * 1000L
        val VIBRATION_PATTERN_MS = longArrayOf(0L, 500L, 350L, 500L, 700L)

        fun resolveVibrator(context: Context): Vibrator? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            }
    }
}
