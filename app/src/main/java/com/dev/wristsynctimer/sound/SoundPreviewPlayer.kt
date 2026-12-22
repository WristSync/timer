package com.dev.wristsynctimer.sound

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import com.dev.wristsynctimer.shared.database.CustomSoundEntity
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SoundPreviewToggleResult {
    STARTED,
    STOPPED,
    FAILED,
}

interface SoundPreviewBackend {
    fun start(
        file: File,
        onCompletion: () -> Unit,
        onError: () -> Unit,
    ): Boolean

    fun stopAndRelease()
}

private class MediaPlayerSoundPreviewBackend : SoundPreviewBackend {
    private var mediaPlayer: MediaPlayer? = null

    override fun start(
        file: File,
        onCompletion: () -> Unit,
        onError: () -> Unit,
    ): Boolean {
        stopAndRelease()
        var player: MediaPlayer? = null
        return try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                setDataSource(file.absolutePath)
                isLooping = false
                setOnCompletionListener { onCompletion() }
                setOnErrorListener { _, what, extra ->
                    Log.w(TAG, "Preview playback error: what=$what extra=$extra")
                    onError()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to start sound preview for ${file.name}", t)
            releasePlayerSafely(player)
            mediaPlayer = null
            false
        }
    }

    override fun stopAndRelease() {
        val player = mediaPlayer
        mediaPlayer = null
        releasePlayerSafely(player)
    }

    private fun releasePlayerSafely(player: MediaPlayer?) {
        if (player == null) return
        try {
            player.setOnCompletionListener(null)
            player.setOnErrorListener(null)
        } catch (_: Throwable) {
            // Ignore cleanup errors on already-released players.
        }
        try {
            if (player.isPlaying) {
                player.stop()
            }
        } catch (_: IllegalStateException) {
            // Player may already be stopped or in error state.
        }
        try {
            player.reset()
        } catch (_: IllegalStateException) {
            // Ignore reset errors before release.
        }
        try {
            player.release()
        } catch (_: Throwable) {
            // Ignore final release errors.
        }
    }

    private companion object {
        const val TAG = "SoundPreviewPlayer"
    }
}

/**
 * Plays one custom `.mp3` alert file at a time using `USAGE_MEDIA` so previewing respects media
 * volume and does not collide with `USAGE_ALARM` ringing playback.
 */
class SoundPreviewPlayer(
    private val soundFileStore: SoundFileStore,
    private val backend: SoundPreviewBackend = MediaPlayerSoundPreviewBackend(),
) {
    private val lock = Any()
    private var currentToken: Long = 0L

    private val _previewingSoundId = MutableStateFlow<String?>(null)
    val previewingSoundId: StateFlow<String?> = _previewingSoundId.asStateFlow()

    fun togglePreview(sound: CustomSoundEntity): SoundPreviewToggleResult = synchronized(lock) {
        if (_previewingSoundId.value == sound.soundId) {
            stopLocked()
            return SoundPreviewToggleResult.STOPPED
        }

        stopLocked()

        val file = soundFileStore.resolveExistingFile(sound.localFileName)
            ?: soundFileStore.resolveExistingFileForSoundId(sound.soundId)
            ?: return SoundPreviewToggleResult.FAILED

        val token = ++currentToken
        _previewingSoundId.value = sound.soundId
        val started = backend.start(
            file = file,
            onCompletion = { stopIfTokenMatches(token) },
            onError = { stopIfTokenMatches(token) },
        )
        if (!started) {
            if (currentToken == token) {
                stopLocked()
            }
            return SoundPreviewToggleResult.FAILED
        }
        SoundPreviewToggleResult.STARTED
    }

    fun stopIfPlaying(soundId: String) {
        synchronized(lock) {
            if (_previewingSoundId.value == soundId) {
                stopLocked()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    fun release() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopIfTokenMatches(token: Long) {
        synchronized(lock) {
            if (currentToken == token) {
                stopLocked()
            }
        }
    }

    private fun stopLocked() {
        currentToken++
        _previewingSoundId.value = null
        backend.stopAndRelease()
    }
}
