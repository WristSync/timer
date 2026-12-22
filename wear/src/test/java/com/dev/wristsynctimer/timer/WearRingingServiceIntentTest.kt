package com.dev.wristsynctimer.timer

import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearRingingServiceIntentTest {

    @Test
    fun shouldPostRingingAlertForStartUpdateAndNullActionsButNotStop() {
        assertTrue(RingingService.shouldPostRingingAlert(TimerIntentContracts.ACTION_RINGING_START))
        assertTrue(RingingService.shouldPostRingingAlert(TimerIntentContracts.ACTION_RINGING_UPDATE))
        assertTrue(RingingService.shouldPostRingingAlert(null))
        assertFalse(RingingService.shouldPostRingingAlert(TimerIntentContracts.ACTION_RINGING_STOP))
    }
}
