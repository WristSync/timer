package com.dev.wristsynctimer.timer

import com.dev.wristsynctimer.shared.timer.TimerIntentContracts
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearRingingServiceIntentTest {

    @Test
    fun shouldPostRingingAlertOnlyForStartAndNullActions() {
        assertTrue(RingingService.shouldPostRingingAlert(TimerIntentContracts.ACTION_RINGING_START))
        assertTrue(RingingService.shouldPostRingingAlert(null))
        assertFalse(RingingService.shouldPostRingingAlert(TimerIntentContracts.ACTION_RINGING_UPDATE))
        assertFalse(RingingService.shouldPostRingingAlert(TimerIntentContracts.ACTION_RINGING_STOP))
    }
}
