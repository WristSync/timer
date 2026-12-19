package com.dev.wristsynctimer.timer

import com.dev.wristsynctimer.timer.RingingForegroundServicePolicy.ForegroundServiceTypeCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingForegroundServicePolicyTest {

    @Test
    fun api34PlusWithExactAlarmTriesSystemExemptedThenMediaPlayback() {
        val candidates = RingingForegroundServicePolicy.selectForegroundServiceTypes(
            sdkInt = 34,
            canScheduleExactAlarms = true,
        )
        assertEquals(
            listOf(
                ForegroundServiceTypeCandidate.SYSTEM_EXEMPTED,
                ForegroundServiceTypeCandidate.MEDIA_PLAYBACK,
            ),
            candidates,
        )

        val api37Candidates = RingingForegroundServicePolicy.selectForegroundServiceTypes(
            sdkInt = 37,
            canScheduleExactAlarms = true,
        )
        assertEquals(
            listOf(
                ForegroundServiceTypeCandidate.SYSTEM_EXEMPTED,
                ForegroundServiceTypeCandidate.MEDIA_PLAYBACK,
            ),
            api37Candidates,
        )
    }

    @Test
    fun api34PlusWithoutExactAlarmUsesMediaPlaybackOnly() {
        val candidates = RingingForegroundServicePolicy.selectForegroundServiceTypes(
            sdkInt = 35,
            canScheduleExactAlarms = false,
        )
        assertEquals(
            listOf(ForegroundServiceTypeCandidate.MEDIA_PLAYBACK),
            candidates,
        )
    }

    @Test
    fun api29To33UsesMediaPlaybackAndApi28UsesNone() {
        assertEquals(
            listOf(ForegroundServiceTypeCandidate.MEDIA_PLAYBACK),
            RingingForegroundServicePolicy.selectForegroundServiceTypes(
                sdkInt = 33,
                canScheduleExactAlarms = true,
            ),
        )
        assertEquals(
            listOf(ForegroundServiceTypeCandidate.MEDIA_PLAYBACK),
            RingingForegroundServicePolicy.selectForegroundServiceTypes(
                sdkInt = 29,
                canScheduleExactAlarms = false,
            ),
        )
        assertEquals(
            listOf(ForegroundServiceTypeCandidate.NONE),
            RingingForegroundServicePolicy.selectForegroundServiceTypes(
                sdkInt = 28,
                canScheduleExactAlarms = true,
            ),
        )
    }

    @Test
    fun bootRecoveryDefersOnlyOnApi35PlusWithoutExactAlarmPermission() {
        assertFalse(
            RingingForegroundServicePolicy.shouldDeferBootRecoveryHandoff(
                isBootCompleted = true,
                sdkInt = 37,
                canScheduleExactAlarms = true,
            ),
        )
        assertTrue(
            RingingForegroundServicePolicy.shouldDeferBootRecoveryHandoff(
                isBootCompleted = true,
                sdkInt = 35,
                canScheduleExactAlarms = false,
            ),
        )
        assertFalse(
            RingingForegroundServicePolicy.shouldDeferBootRecoveryHandoff(
                isBootCompleted = false,
                sdkInt = 35,
                canScheduleExactAlarms = false,
            ),
        )
        assertFalse(
            RingingForegroundServicePolicy.shouldDeferBootRecoveryHandoff(
                isBootCompleted = true,
                sdkInt = 34,
                canScheduleExactAlarms = false,
            ),
        )
    }
}
