package com.dev.wristsynctimer

import android.content.Context
import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.CustomSoundDao
import com.dev.wristsynctimer.shared.database.TimerPresetDao
import com.dev.wristsynctimer.shared.database.WristSyncDatabase
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.sound.SoundFileStore
import com.dev.wristsynctimer.shared.sync.DefaultTimerSyncPublisher
import com.dev.wristsynctimer.shared.sync.PhonePresetSyncController
import com.dev.wristsynctimer.shared.sync.PlayServicesWearableSyncTransport
import com.dev.wristsynctimer.shared.sync.SyncTransport
import com.dev.wristsynctimer.shared.sync.TimerSyncEngine
import com.dev.wristsynctimer.shared.sync.TimerSyncPublisher
import com.dev.wristsynctimer.permissions.DefaultPhonePermissionChecker
import com.dev.wristsynctimer.permissions.NotificationPermissionPromptStore
import com.dev.wristsynctimer.permissions.PhonePermissionChecker
import com.dev.wristsynctimer.permissions.SharedPreferencesNotificationPermissionPromptStore
import com.dev.wristsynctimer.shared.timer.ExactAlarmHelper
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.TimerConflictResolver
import com.dev.wristsynctimer.shared.timer.TimerRingingController
import com.dev.wristsynctimer.sound.ContentResolverSoundImporter
import com.dev.wristsynctimer.sound.PhoneSoundImporter
import com.dev.wristsynctimer.sound.SoundPreviewPlayer
import com.dev.wristsynctimer.timer.NotificationHelper
import com.dev.wristsynctimer.timer.TimerExpiredReceiver
import com.dev.wristsynctimer.timer.TimerRingingServiceBridge
import com.dev.wristsynctimer.ui.theme.SharedPreferencesThemePreferences
import com.dev.wristsynctimer.ui.theme.ThemePreferences
import com.dev.wristsynctimer.widget.DefaultPhoneWidgetRefresher
import com.dev.wristsynctimer.widget.PhoneTimerNotificationAndWidgetBridge
import com.dev.wristsynctimer.widget.PhoneWidgetRefresher
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.NodeClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency injection container for the phone (`:app`) module.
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
    val capabilityClient: CapabilityClient
    val messageClient: MessageClient
    val dataClient: DataClient
    val nodeClient: NodeClient
    val wearableSyncTransport: PlayServicesWearableSyncTransport
    val syncTransport: SyncTransport
    val timerSyncPublisher: TimerSyncPublisher
    val ringingController: TimerRingingController
    val timerController: LocalTimerController
    val timerSyncEngine: TimerSyncEngine
    val presetSyncController: PhonePresetSyncController
    val soundImporter: PhoneSoundImporter
    val soundPreviewPlayer: SoundPreviewPlayer
    val permissionChecker: PhonePermissionChecker
    val notificationPermissionPromptStore: NotificationPermissionPromptStore
    val themePreferences: ThemePreferences
    val widgetRefresher: PhoneWidgetRefresher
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

    override val capabilityClient: CapabilityClient by lazy {
        Wearable.getCapabilityClient(applicationContext)
    }

    override val messageClient: MessageClient by lazy {
        Wearable.getMessageClient(applicationContext)
    }

    override val dataClient: DataClient by lazy {
        Wearable.getDataClient(applicationContext)
    }

    override val nodeClient: NodeClient by lazy {
        Wearable.getNodeClient(applicationContext)
    }

    override val wearableSyncTransport: PlayServicesWearableSyncTransport by lazy {
        PlayServicesWearableSyncTransport(
            capabilityClient = capabilityClient,
            messageClient = messageClient,
            dataClient = dataClient,
            nodeClient = nodeClient,
        )
    }

    override val syncTransport: SyncTransport
        get() = wearableSyncTransport

    override val timerSyncPublisher: TimerSyncPublisher by lazy {
        DefaultTimerSyncPublisher(
            activeTimerDao = activeTimerDao,
            transport = syncTransport,
            deviceOrigin = DeviceOrigin.PHONE,
            conflictResolver = timerConflictResolver,
        )
    }

    private val ringingServiceBridge: TimerRingingServiceBridge by lazy {
        TimerRingingServiceBridge(
            context = applicationContext,
            exactAlarmHelper = exactAlarmHelper,
            notificationHelper = notificationHelper,
        )
    }

    override val widgetRefresher: PhoneWidgetRefresher by lazy {
        DefaultPhoneWidgetRefresher(applicationContext)
    }

    private val timerNotificationAndWidgetBridge: PhoneTimerNotificationAndWidgetBridge by lazy {
        PhoneTimerNotificationAndWidgetBridge(
            notificationBridge = notificationHelper,
            widgetRefresher = widgetRefresher,
        )
    }

    override val ringingController: TimerRingingController
        get() = ringingServiceBridge

    override val timerController: LocalTimerController by lazy {
        LocalTimerController(
            activeTimerDao = activeTimerDao,
            deviceOrigin = DeviceOrigin.PHONE,
            alarmScheduler = exactAlarmHelper,
            ringingController = ringingServiceBridge,
            notificationBridge = timerNotificationAndWidgetBridge,
            conflictResolver = timerConflictResolver,
            syncPublisher = timerSyncPublisher,
        )
    }

    override val timerSyncEngine: TimerSyncEngine by lazy {
        TimerSyncEngine(
            localTimerController = timerController,
            syncPublisher = timerSyncPublisher,
            transport = syncTransport,
            localDeviceOrigin = DeviceOrigin.PHONE,
        )
    }

    override val presetSyncController: PhonePresetSyncController by lazy {
        PhonePresetSyncController(
            timerPresetDao = timerPresetDao,
            customSoundDao = customSoundDao,
            soundFileStore = soundFileStore,
            transport = syncTransport,
        )
    }

    override val soundImporter: PhoneSoundImporter by lazy {
        ContentResolverSoundImporter(
            context = applicationContext,
            presetSyncController = presetSyncController,
        )
    }

    override val soundPreviewPlayer: SoundPreviewPlayer by lazy {
        SoundPreviewPlayer(soundFileStore = soundFileStore)
    }

    override val permissionChecker: PhonePermissionChecker by lazy {
        DefaultPhonePermissionChecker(
            notificationHelper = notificationHelper,
            exactAlarmHelper = exactAlarmHelper,
        )
    }

    private val uiPreferences by lazy {
        applicationContext.getSharedPreferences(
            SharedPreferencesThemePreferences.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
    }

    override val notificationPermissionPromptStore: NotificationPermissionPromptStore by lazy {
        SharedPreferencesNotificationPermissionPromptStore(uiPreferences)
    }

    override val themePreferences: ThemePreferences by lazy {
        SharedPreferencesThemePreferences(uiPreferences)
    }
}
