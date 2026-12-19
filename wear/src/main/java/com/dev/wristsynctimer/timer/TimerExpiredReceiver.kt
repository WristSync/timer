package com.dev.wristsynctimer.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.dev.wristsynctimer.WristSyncWearApplication
import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import kotlinx.coroutines.launch

/**
 * Triggered by `AlarmManager` when a timer expires; updates Room state to `RINGING` and hands off
 * audio playback to [RingingService] via `ContextCompat.startForegroundService(...)`.
 */
class TimerExpiredReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TimerIntentContracts.ACTION_TIMER_EXPIRED) return
        val timerId = intent.getStringExtra(TimerIntentContracts.EXTRA_TIMER_ID)
        if (timerId.isNullOrBlank()) return

        val appContext = context.applicationContext
        val container = (appContext as WristSyncWearApplication).container
        val wakeLock = appContext.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "${appContext.packageName}:TimerExpired")
            ?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }

        val pendingResult = goAsync()
        container.applicationScope.launch {
            try {
                container.timerController.onTimerExpired(timerId)
            } finally {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val WAKE_LOCK_TIMEOUT_MS: Long = 10_000L
    }
}
