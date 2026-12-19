package com.dev.wristsynctimer

import android.content.Context
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.database.TimerPresetDao
import com.dev.wristsynctimer.shared.database.WristSyncDatabase
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import com.dev.wristsynctimer.shared.timer.ExactAlarmHelper
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.TimerConflictResolver
import com.dev.wristsynctimer.timer.NotificationHelper
import com.dev.wristsynctimer.timer.TimerExpiredReceiver
import com.dev.wristsynctimer.timer.TimerRingingServiceBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency injection container for the Wear OS (`:wear`) module.
 */
interface AppContainer {
    val applicationContext: Context
    val applicationScope: CoroutineScope
    val database: WristSyncDatabase
    val timerPresetDao: TimerPresetDao
    val activeTimerDao: ActiveTimerDao
    val customSoundDao: CustomSoundDao
    val soundFileStore: SoundFileStore
    val exactAlarmHelper: ExactAlarmHelper
    val notificationHelper: NotificationHelper
    val timerConflictResolver: TimerConflictResolver
    val timerController: LocalTimerController
}

class DefaultAppContainer(context: Context) : AppContainer {
    override val applicationContext: Context = context.applicationContext
    override val applicationScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val database: WristSyncDatabase by lazy {
        WristSyncDatabase.create(applicationContext)
    }

    override val timerPresetDao: TimerPresetDao
        get() = database.timerPresetDao()

    override val activeTimerDao: ActiveTimerDao
        get() = database.activeTimerDao()

    override val customSoundDao: CustomSoundDao
        get() = database.customSoundDao()

    override val soundFileStore: SoundFileStore by lazy {
        SoundFileStore(applicationContext)
    }

    override val exactAlarmHelper: ExactAlarmHelper by lazy {
        ExactAlarmHelper(
            context = applicationContext,
            receiverClass = TimerExpiredReceiver::class.java,
        )
    }

    override val notificationHelper: NotificationHelper by lazy {
        NotificationHelper(applicationContext)
    }

    override val timerConflictResolver: TimerConflictResolver by lazy {
        TimerConflictResolver()
    }

    private val ringingServiceBridge: TimerRingingServiceBridge by lazy {
        TimerRingingServiceBridge(
            context = applicationContext,
            exactAlarmHelper = exactAlarmHelper,
            notificationHelper = notificationHelper,
        )
    }

    override val timerController: LocalTimerController by lazy {
        LocalTimerController(
            activeTimerDao = activeTimerDao,
            deviceOrigin = DeviceOrigin.WEAR,
            alarmScheduler = exactAlarmHelper,
            ringingController = ringingServiceBridge,
            notificationBridge = notificationHelper,
            conflictResolver = timerConflictResolver,
        )
    }
}
