package com.dev.wristsynctimer.timer

import android.os.Build

/**
 * Pure Kotlin policy selecting foreground-service types and boot-recovery deferral rules
 * across Android versions for [RingingService] and [TimerRingingServiceBridge].
 */
object RingingForegroundServicePolicy {
    enum class ForegroundServiceTypeCandidate {
        SYSTEM_EXEMPTED,
        MEDIA_PLAYBACK,
        NONE,
    }

    const val BOOT_FGS_HANDOFF_DELAY_MS: Long = 25_000L

    fun selectForegroundServiceTypes(
        sdkInt: Int,
        canScheduleExactAlarms: Boolean,
    ): List<ForegroundServiceTypeCandidate> = when {
        sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && canScheduleExactAlarms ->
            listOf(
                ForegroundServiceTypeCandidate.SYSTEM_EXEMPTED,
                ForegroundServiceTypeCandidate.MEDIA_PLAYBACK,
            )
        sdkInt >= Build.VERSION_CODES.Q ->
            listOf(ForegroundServiceTypeCandidate.MEDIA_PLAYBACK)
        else ->
            listOf(ForegroundServiceTypeCandidate.NONE)
    }

    fun shouldDeferBootRecoveryHandoff(
        isBootCompleted: Boolean,
        sdkInt: Int,
        canScheduleExactAlarms: Boolean,
    ): Boolean = isBootCompleted &&
        sdkInt >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
        !canScheduleExactAlarms
}
