package com.dev.wristsynctimer.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.dev.wristsynctimer.WristSyncWearApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Recovers active timers on device reboot, clock change, or timezone change on `:wear`.
 */
class BootAndTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val appContext = context.applicationContext
        val container = (appContext as WristSyncWearApplication).container
        val wakeLock = appContext.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "${appContext.packageName}:BootRecovery")
            ?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }

        val pendingResult = goAsync()
        container.applicationScope.launch {
            try {
                container.timerController.recoverAfterBootOrClockChange(
                    isBootCompleted = action == Intent.ACTION_BOOT_COMPLETED,
                )
                runCatching {
                    container.timerSyncEngine.reconcileWithPeer()
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                }
            } finally {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val WAKE_LOCK_TIMEOUT_MS: Long = 15_000L
        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
