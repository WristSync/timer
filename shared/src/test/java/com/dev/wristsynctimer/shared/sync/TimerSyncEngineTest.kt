package com.dev.wristsynctimer.shared.sync

import com.dev.wristsynctimer.shared.database.ActiveTimerDao
import com.dev.wristsynctimer.shared.database.ActiveTimerEntity
import com.dev.wristsynctimer.shared.model.DeviceOrigin
import com.dev.wristsynctimer.shared.model.TimerStatus
import com.dev.wristsynctimer.shared.timer.ExactAlarmScheduleResult
import com.dev.wristsynctimer.shared.timer.LocalTimerController
import com.dev.wristsynctimer.shared.timer.RemoteActionApplyResult
import com.dev.wristsynctimer.shared.timer.TimerAlarmScheduler
import com.dev.wristsynctimer.shared.timer.TimerConflictResolver
import com.dev.wristsynctimer.shared.timer.TimerNotificationBridge
import com.dev.wristsynctimer.shared.timer.TimerRingingController
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerSyncEngineTest {

    private class FakeActiveTimerDao : ActiveTimerDao {
        private val rows = LinkedHashMap<String, ActiveTimerEntity>()
        private val flow = MutableStateFlow<List<ActiveTimerEntity>>(emptyList())

        override fun observeActiveTimers(): Flow<List<ActiveTimerEntity>> =
            flow.map { sortedActive(it) }

        override suspend fun getActiveTimers(): List<ActiveTimerEntity> =
            sortedActive(rows.values)

        override fun observeActiveTimerById(timerId: String): Flow<ActiveTimerEntity?> =
            flow.map { list -> list.find { it.timerId == timerId && it.status.isActive } }

        override suspend fun getById(timerId: String): ActiveTimerEntity? = rows[timerId]

        override suspend fun getAllIncludingTombstones(): List<ActiveTimerEntity> =
            rows.values.toList()

        override fun observeNextExpiringTimer(): Flow<ActiveTimerEntity?> =
            flow.map { list ->
                list.filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
                    .minByOrNull { it.endTimeEpochMs!! }
            }

        override suspend fun getNextExpiringTimer(): ActiveTimerEntity? =
            rows.values
                .filter { it.status == TimerStatus.RUNNING && it.endTimeEpochMs != null }
                .minByOrNull { it.endTimeEpochMs!! }

        override suspend fun upsert(timer: ActiveTimerEntity) {
            rows[timer.timerId] = timer
            emit()
        }

        override suspend fun upsertAll(timers: List<ActiveTimerEntity>) {
            for (timer in timers) {
                rows[timer.timerId] = timer
            }
            emit()
        }

        override fun observeRecentTimers(limit: Int): Flow<List<ActiveTimerEntity>> =
            flow.map { list ->
                list.filter { it.status.isTerminal && it.originalDurationMs > 0L }
                    .sortedWith(
                        compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
                            .thenByDescending { it.timerId },
                    )
                    .take(limit)
            }

        override suspend fun pruneExpiredTombstones(cutoffEpochMs: Long): Int {
            val retainedIds = rows.values
                .filter { it.status.isTerminal && it.originalDurationMs > 0L }
                .sortedWith(
                    compareByDescending<ActiveTimerEntity> { it.updatedAtEpochMs }
                        .thenByDescending { it.timerId },
                )
                .take(ActiveTimerDao.DEFAULT_RECENT_TIMERS_LIMIT)
                .mapTo(mutableSetOf()) { it.timerId }
            val toDelete = rows.values
                .filter {
                    it.status.isTerminal &&
                        it.updatedAtEpochMs < cutoffEpochMs &&
                        it.timerId !in retainedIds
                }
                .map { it.timerId }
            for (id in toDelete) {
                rows.remove(id)
            }
            if (toDelete.isNotEmpty()) emit()
            return toDelete.size
        }

        override suspend fun deleteById(timerId: String) {
            if (rows.remove(timerId) != null) emit()
        }

        private fun sortedActive(source: Collection<ActiveTimerEntity>): List<ActiveTimerEntity> =
            source.filter { it.status.isActive }.sortedWith(
                compareBy<ActiveTimerEntity>(
                    {
                        when (it.status) {
                            TimerStatus.RINGING -> 0
                            TimerStatus.RUNNING -> 1
                            else -> 2
                        }
                    },
                    { it.endTimeEpochMs ?: Long.MAX_VALUE },
                    { -it.updatedAtEpochMs },
                ),
            )

        private fun emit() {
            flow.value = rows.values.toList()
        }
    }

    private class FakeAlarmScheduler : TimerAlarmScheduler {
        val scheduled = LinkedHashMap<String, Long>()
        val cancelled = mutableListOf<String>()

        override fun canScheduleExactAlarms(): Boolean = true

        override fun scheduleTimerAlarm(
            timerId: String,
            triggerAtEpochMs: Long,
        ): ExactAlarmScheduleResult {
            scheduled[timerId] = triggerAtEpochMs
            return ExactAlarmScheduleResult.SCHEDULED_EXACT
        }

        override fun cancelTimerAlarm(timerId: String) {
            cancelled.add(timerId)
            scheduled.remove(timerId)
        }
    }

    private class FakeRingingController : TimerRingingController {
        data class Call(val timerId: String, val totalRingingCount: Int, val isBoot: Boolean? = null)

        val startCalls = mutableListOf<Call>()
        val updateCalls = mutableListOf<Call>()
        val recoveryCalls = mutableListOf<Call>()
        var stopCalls: Int = 0

        override fun startRinging(timer: ActiveTimerEntity, totalRingingCount: Int) {
            startCalls.add(Call(timer.timerId, totalRingingCount))
        }

        override fun updateRinging(primaryTimer: ActiveTimerEntity, totalRingingCount: Int) {
            updateCalls.add(Call(primaryTimer.timerId, totalRingingCount))
        }

        override fun startRingingAfterRecovery(
            primaryTimer: ActiveTimerEntity,
            totalRingingCount: Int,
            isBootCompleted: Boolean,
        ) {
            recoveryCalls.add(Call(primaryTimer.timerId, totalRingingCount, isBootCompleted))
        }

        override fun stopRinging() {
            stopCalls += 1
        }
    }

    private class FakeNotificationBridge : TimerNotificationBridge {
        var lastSyncedTimers: List<ActiveTimerEntity> = emptyList()
        var syncCount: Int = 0

        override fun syncActiveTimerNotifications(activeTimers: List<ActiveTimerEntity>) {
            lastSyncedTimers = activeTimers
            syncCount += 1
        }
    }

    private class RecordingSyncTransport(
        private val localNodeId: String,
        private val remoteSnapshotsProvider: () -> List<RemoteTimerSnapshotItem> = { emptyList() },
        private val onActionSent: (ByteArray) -> Unit = {},
        private val onSnapshotPublished: (String, Long) -> Unit = { _, _ -> },
    ) : SyncTransport {
        val sentActions = mutableListOf<ByteArray>()
        val publishedSnapshots = mutableListOf<Pair<String, Long>>()

        fun clearRecordedCalls() {
            sentActions.clear()
            publishedSnapshots.clear()
        }

        override suspend fun getLocalNodeId(): String = localNodeId

        override suspend fun getReachablePeerNodeIds(): Set<String> = setOf("peer-node")

        override suspend fun sendTimerAction(payloadBytes: ByteArray): Int {
            sentActions.add(payloadBytes.copyOf())
            onActionSent(payloadBytes)
            return 1
        }

        override suspend fun putTimerStateSnapshot(
            payloadJson: String,
            updatedAtEpochMs: Long,
        ): Boolean {
            publishedSnapshots.add(payloadJson to updatedAtEpochMs)
            onSnapshotPublished(payloadJson, updatedAtEpochMs)
            return true
        }

        override suspend fun getRemoteTimerStateSnapshots(): List<RemoteTimerSnapshotItem> =
            remoteSnapshotsProvider()

        override suspend fun putPresetSnapshot(payloadJson: String, updatedAtEpochMs: Long): Boolean =
            true

        override suspend fun getRemotePresetSnapshots(): List<RemotePresetSnapshotItem> = emptyList()

        override suspend fun putSoundAsset(
            soundId: String,
            displayName: String,
            localFileName: String,
            sha256: String,
            updatedAtEpochMs: Long,
            file: File,
        ): Boolean = true

        override suspend fun deleteSoundAsset(soundId: String): Boolean = true

        override suspend fun getLocalPublishedSoundAssetDigests(): Map<String, String> = emptyMap()

        override suspend fun getRemoteSoundAssets(): List<IncomingSoundAsset> = emptyList()
    }

    private class TestNode(
        val origin: String,
        nodeId: String,
        var nowMs: Long = 1_000_000L,
        uuids: List<String> = listOf("timer-1", "timer-2", "timer-3", "timer-4"),
        remoteSnapshotsProvider: () -> List<RemoteTimerSnapshotItem> = { emptyList() },
        onActionSent: (ByteArray) -> Unit = {},
        onSnapshotPublished: (String, Long) -> Unit = { _, _ -> },
    ) {
        private var uuidIndex = 0
        val dao = FakeActiveTimerDao()
        val alarms = FakeAlarmScheduler()
        val ringing = FakeRingingController()
        val notifications = FakeNotificationBridge()
        val transport = RecordingSyncTransport(
            localNodeId = nodeId,
            remoteSnapshotsProvider = remoteSnapshotsProvider,
            onActionSent = onActionSent,
            onSnapshotPublished = onSnapshotPublished,
        )
        val resolver = TimerConflictResolver(
            uuidProvider = { uuids.getOrElse(uuidIndex++) { "generated-$uuidIndex" } },
        )
        val publisher = DefaultTimerSyncPublisher(
            activeTimerDao = dao,
            transport = transport,
            deviceOrigin = origin,
            conflictResolver = resolver,
            clock = { nowMs },
        )
        val controller = LocalTimerController(
            activeTimerDao = dao,
            deviceOrigin = origin,
            alarmScheduler = alarms,
            ringingController = ringing,
            notificationBridge = notifications,
            conflictResolver = resolver,
            clock = { nowMs },
            syncPublisher = publisher,
        )
        val engine = TimerSyncEngine(
            localTimerController = controller,
            syncPublisher = publisher,
            transport = transport,
            localDeviceOrigin = origin,
        )
    }

    @Test
    fun localMutationsSendActionMessageAndPublishUrgentSnapshot() = runBlocking {
        val phone = TestNode(origin = DeviceOrigin.PHONE, nodeId = "phone-node")

        // 1. Start
        val started = phone.controller.startTimer(label = "Pasta", durationMs = 60_000L, presetId = "p1")
        assertEquals(1, phone.transport.sentActions.size)
        assertEquals(1, phone.transport.publishedSnapshots.size)
        val startAction = SyncPayloadCodec.decodeAction(phone.transport.sentActions.last())
        assertTrue(startAction is TimerActionPayload.Start)
        assertEquals(started.timerId, startAction.timerId)
        val startSnap = SyncPayloadCodec.decodeActiveTimerSnapshot(
            phone.transport.publishedSnapshots.last().first,
        )
        assertEquals(DeviceOrigin.PHONE, startSnap.sourceDevice)
        assertEquals(1, startSnap.timers.size)
        assertEquals(TimerStatus.RUNNING, startSnap.timers.single().status)

        // 2. Pause
        phone.nowMs += 10_000L
        val paused = phone.controller.pauseTimer(started.timerId)!!
        assertEquals(2, phone.transport.sentActions.size)
        assertEquals(2, phone.transport.publishedSnapshots.size)
        val pauseAction = SyncPayloadCodec.decodeAction(phone.transport.sentActions.last())
        assertTrue(pauseAction is TimerActionPayload.Pause)
        assertEquals(50_000L, (pauseAction as TimerActionPayload.Pause).remainingMs)
        assertEquals(TimerStatus.PAUSED, paused.status)

        // 3. Resume
        phone.nowMs += 5_000L
        val resumed = phone.controller.resumeTimer(started.timerId)!!
        assertEquals(3, phone.transport.sentActions.size)
        assertEquals(3, phone.transport.publishedSnapshots.size)
        val resumeAction = SyncPayloadCodec.decodeAction(phone.transport.sentActions.last())
        assertTrue(resumeAction is TimerActionPayload.Resume)
        assertEquals(resumed.endTimeEpochMs, (resumeAction as TimerActionPayload.Resume).endTimeEpochMs)

        // 4. Restart
        phone.nowMs += 2_000L
        val restarted = phone.controller.restartTimer(started.timerId)!!
        assertEquals(4, phone.transport.sentActions.size)
        assertEquals(4, phone.transport.publishedSnapshots.size)
        val restartAction = SyncPayloadCodec.decodeAction(phone.transport.sentActions.last())
        assertTrue(restartAction is TimerActionPayload.Restart)
        restartAction as TimerActionPayload.Restart
        assertEquals(started.timerId, restartAction.timerId)
        assertEquals(restarted.restartedTimer.timerId, restartAction.newTimerId)
        assertEquals(TimerStatus.CANCELLED, restartAction.previousTerminalStatus)

        // 5. Dismiss
        phone.nowMs += 3_000L
        val dismissed = phone.controller.dismissTimer(restarted.restartedTimer.timerId)!!
        assertEquals(5, phone.transport.sentActions.size)
        assertEquals(5, phone.transport.publishedSnapshots.size)
        val dismissAction = SyncPayloadCodec.decodeAction(phone.transport.sentActions.last())
        assertTrue(dismissAction is TimerActionPayload.Dismiss)
        assertEquals(dismissed.timerId, dismissAction.timerId)
        assertEquals(TimerStatus.DISMISSED, (dismissAction as TimerActionPayload.Dismiss).terminalStatus)
    }

    @Test
    fun remoteActionsUpdateStateAlarmsAndRingingWithoutEchoing() = runBlocking {
        val watch = TestNode(origin = DeviceOrigin.WEAR, nodeId = "watch-node", nowMs = 10_000L)

        // Future Start from phone
        val startResult = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Start(
                timerId = "t-future",
                label = "Tea",
                originalDurationMs = 30_000L,
                endTimeEpochMs = 40_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 10_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.APPLIED, startResult)
        assertEquals(40_000L, watch.alarms.scheduled["t-future"])
        assertEquals(0, watch.transport.sentActions.size)
        assertEquals(0, watch.transport.publishedSnapshots.size)

        // Pause
        val pauseResult = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Pause(
                timerId = "t-future",
                remainingMs = 20_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 20_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.APPLIED, pauseResult)
        assertNull(watch.alarms.scheduled["t-future"])
        assertEquals(TimerStatus.PAUSED, watch.dao.getById("t-future")?.status)

        // Resume into future
        val resumeResult = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Resume(
                timerId = "t-future",
                remainingMs = 20_000L,
                endTimeEpochMs = 45_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 25_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.APPLIED, resumeResult)
        assertEquals(45_000L, watch.alarms.scheduled["t-future"])

        // Already-expired Start immediately rings via startRingingAfterRecovery
        val expiredStart = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Start(
                timerId = "t-expired",
                label = "Egg",
                originalDurationMs = 5_000L,
                endTimeEpochMs = 5_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 10_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.APPLIED, expiredStart)
        assertEquals(TimerStatus.RINGING, watch.dao.getById("t-expired")?.status)
        assertEquals(1, watch.ringing.recoveryCalls.size)
        assertEquals("t-expired", watch.ringing.recoveryCalls.single().timerId)
        assertEquals(false, watch.ringing.recoveryCalls.single().isBoot)

        // Second ringing timer via expired Resume
        watch.engine.onRemoteActionReceived(
            TimerActionPayload.Resume(
                timerId = "t-future",
                remainingMs = 0L,
                endTimeEpochMs = 10_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 26_000L,
            ),
        )
        assertEquals(TimerStatus.RINGING, watch.dao.getById("t-future")?.status)
        assertEquals(2, watch.ringing.recoveryCalls.size)
        assertEquals(2, watch.ringing.recoveryCalls.last().totalRingingCount)

        // Dismiss one ringing timer -> updateRinging with remaining count 1
        val dismissOne = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Dismiss(
                timerId = "t-expired",
                terminalStatus = TimerStatus.DISMISSED,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 30_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.APPLIED, dismissOne)
        assertEquals(1, watch.ringing.updateCalls.size)
        assertEquals("t-future", watch.ringing.updateCalls.single().timerId)
        assertEquals(1, watch.ringing.updateCalls.single().totalRingingCount)

        // Restart the remaining ringing timer -> stops ringing old, schedules fresh UUID
        val restartResult = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Restart(
                timerId = "t-future",
                newTimerId = "t-restarted",
                label = "Tea",
                originalDurationMs = 30_000L,
                endTimeEpochMs = 61_000L,
                previousTerminalStatus = TimerStatus.DISMISSED,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 31_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.APPLIED, restartResult)
        assertEquals(TimerStatus.DISMISSED, watch.dao.getById("t-future")?.status)
        assertEquals(TimerStatus.RUNNING, watch.dao.getById("t-restarted")?.status)
        assertEquals(61_000L, watch.alarms.scheduled["t-restarted"])
        assertEquals(1, watch.ringing.stopCalls)

        // Dismiss-before-Start tombstone blocks resurrection
        watch.engine.onRemoteActionReceived(
            TimerActionPayload.Dismiss(
                timerId = "t-ghost",
                terminalStatus = TimerStatus.DISMISSED,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 50_000L,
            ),
        )
        val staleStart = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Start(
                timerId = "t-ghost",
                label = "Ghost",
                originalDurationMs = 15_000L,
                endTimeEpochMs = 65_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 40_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.IGNORED, staleStart)
        assertEquals(TimerStatus.DISMISSED, watch.dao.getById("t-ghost")?.status)

        // Confirm zero echo broadcasts across all remote actions
        assertEquals(0, watch.transport.sentActions.size)
        assertEquals(0, watch.transport.publishedSnapshots.size)
    }

    @Test
    fun ownOriginPayloadsIgnoredAndOutOfOrderPauseTriggersSnapshotReconcile() = runBlocking {
        var remoteSnapshotQueries = 0
        val latestPhoneJson = SyncPayloadCodec.encodeActiveTimerSnapshot(
            ActiveTimerSnapshot(
                sourceDevice = DeviceOrigin.PHONE,
                generatedAtEpochMs = 5_000L,
                timers = listOf(
                    SyncedActiveTimer(
                        timerId = "t-missing",
                        label = "Laundry",
                        originalDurationMs = 60_000L,
                        remainingMs = 45_000L,
                        endTimeEpochMs = null,
                        status = TimerStatus.PAUSED,
                        originDevice = DeviceOrigin.PHONE,
                        updatedAtEpochMs = 5_000L,
                    ),
                ),
            ),
        )
        val watch = TestNode(
            origin = DeviceOrigin.WEAR,
            nodeId = "watch-node",
            nowMs = 6_000L,
            remoteSnapshotsProvider = {
                remoteSnapshotQueries += 1
                listOf(RemoteTimerSnapshotItem("phone-node", latestPhoneJson, 5_000L))
            },
        )

        // Own-origin action ignored
        val ownAction = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Start(
                timerId = "t-own",
                label = "Self",
                originalDurationMs = 10_000L,
                endTimeEpochMs = 16_000L,
                originDevice = DeviceOrigin.WEAR,
                sentAtEpochMs = 6_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.IGNORED, ownAction)
        assertNull(watch.dao.getById("t-own"))

        // Own-origin snapshot ignored
        val ownSnap = watch.engine.onRemoteTimerSnapshotReceived(
            ActiveTimerSnapshot(
                sourceDevice = DeviceOrigin.WEAR,
                generatedAtEpochMs = 6_000L,
                timers = emptyList(),
            ),
        )
        assertNull(ownSnap)

        // Out-of-order Pause triggers reconcileWithPeer()
        val pauseOutcome = watch.engine.onRemoteActionReceived(
            TimerActionPayload.Pause(
                timerId = "t-missing",
                remainingMs = 45_000L,
                originDevice = DeviceOrigin.PHONE,
                sentAtEpochMs = 5_000L,
            ),
        )
        assertEquals(RemoteActionApplyResult.NEEDS_SNAPSHOT_RECONCILIATION, pauseOutcome)
        assertEquals(1, remoteSnapshotQueries)
        assertEquals(TimerStatus.PAUSED, watch.dao.getById("t-missing")?.status)
        assertEquals(0, watch.transport.sentActions.size)
        assertEquals(0, watch.transport.publishedSnapshots.size)
    }

    @Test
    fun twoDeviceBusConvergesWithoutEchoLoopsOnLiveActionsAndReconnect() = runBlocking {
        var connected = true
        var phoneStoredSnapshot: RemoteTimerSnapshotItem? = null
        var watchStoredSnapshot: RemoteTimerSnapshotItem? = null
        lateinit var phone: TestNode
        lateinit var watch: TestNode

        phone = TestNode(
            origin = DeviceOrigin.PHONE,
            nodeId = "phone-node",
            nowMs = 1_000L,
            uuids = listOf("timer-a"),
            remoteSnapshotsProvider = { listOfNotNull(watchStoredSnapshot) },
            onActionSent = { bytes ->
                if (connected) {
                    runBlocking { watch.engine.onRemoteActionBytesReceived(bytes) }
                }
            },
            onSnapshotPublished = { json, updatedAt ->
                phoneStoredSnapshot = RemoteTimerSnapshotItem("phone-node", json, updatedAt)
                if (connected) {
                    runBlocking { watch.engine.onRemoteTimerSnapshotJsonReceived(json) }
                }
            },
        )
        watch = TestNode(
            origin = DeviceOrigin.WEAR,
            nodeId = "watch-node",
            nowMs = 1_000L,
            uuids = listOf("timer-b"),
            remoteSnapshotsProvider = { listOfNotNull(phoneStoredSnapshot) },
            onActionSent = { bytes ->
                if (connected) {
                    runBlocking { phone.engine.onRemoteActionBytesReceived(bytes) }
                }
            },
            onSnapshotPublished = { json, updatedAt ->
                watchStoredSnapshot = RemoteTimerSnapshotItem("watch-node", json, updatedAt)
                if (connected) {
                    runBlocking { phone.engine.onRemoteTimerSnapshotJsonReceived(json) }
                }
            },
        )

        // Live start on phone mirrors to watch with zero echo actions
        val timerA = phone.controller.startTimer(label = "Laundry", durationMs = 10_000L)
        assertEquals(1, phone.transport.sentActions.size)
        assertEquals(0, watch.transport.sentActions.size)
        assertEquals(timerA.timerId, watch.dao.getActiveTimers().single().timerId)

        // Both devices expire offline and diverge
        connected = false
        phone.transport.clearRecordedCalls()
        watch.transport.clearRecordedCalls()
        phone.nowMs = 12_000L
        watch.nowMs = 12_000L
        phone.controller.onTimerExpired(timerA.timerId)
        watch.controller.onTimerExpired(timerA.timerId)
        assertEquals(TimerStatus.RINGING, watch.dao.getById(timerA.timerId)?.status)

        // Phone dismisses ringing timer A; watch starts ad-hoc timer B while disconnected
        phone.controller.dismissTimer(timerA.timerId)
        val timerB = watch.controller.startTimer(label = "Coffee", durationMs = 30_000L)
        phone.transport.clearRecordedCalls()
        watch.transport.clearRecordedCalls()

        // Reconnect: watch reconciles with phone -> A stops ringing immediately, B mirrors to phone
        connected = true
        val watchReconcile = watch.engine.reconcileWithPeer()
        assertTrue(watchReconcile.localChanged)
        assertTrue(watchReconcile.remoteWasBehind)
        assertEquals(TimerStatus.DISMISSED, watch.dao.getById(timerA.timerId)?.status)
        assertEquals(1, watch.ringing.stopCalls)
        assertEquals(TimerStatus.DISMISSED, phone.dao.getById(timerA.timerId)?.status)
        assertEquals(TimerStatus.RUNNING, phone.dao.getById(timerB.timerId)?.status)

        // Zero action echoes, finite snapshot convergence (1 hop)
        assertEquals(0, watch.transport.sentActions.size)
        assertEquals(0, phone.transport.sentActions.size)
        assertEquals(1, watch.transport.publishedSnapshots.size)
        assertEquals(0, phone.transport.publishedSnapshots.size)
    }

    @Test
    fun snapshotReconciliationEnforcesTerminalWinsTombstonePruningAndExpiredRinging() =
        runBlocking {
            val retention = TimerConflictResolver.TOMBSTONE_RETENTION_MS
            val now = retention + 100_000L
            val watch = TestNode(origin = DeviceOrigin.WEAR, nodeId = "watch-node", nowMs = now)

            // Local ringing timer that remote dismissed with an OLDER timestamp (Terminal-State Wins)
            watch.dao.upsert(
                ActiveTimerEntity(
                    timerId = "t-term",
                    label = "Ring",
                    originalDurationMs = 10_000L,
                    remainingMs = 0L,
                    endTimeEpochMs = null,
                    status = TimerStatus.RINGING,
                    originDevice = DeviceOrigin.WEAR,
                    updatedAtEpochMs = now,
                ),
            )
            // Local expired tombstone (>48h old) blocking stale remote RUNNING timer
            // (seed 5 newer tombstones so t-old-tomb is past the top-5 retention window).
            watch.dao.upsertAll(
                (1..5).map { index ->
                    ActiveTimerEntity(
                        timerId = "t-recent-$index",
                        label = "Recent $index",
                        originalDurationMs = 10_000L,
                        remainingMs = 0L,
                        endTimeEpochMs = null,
                        status = TimerStatus.DISMISSED,
                        originDevice = DeviceOrigin.WEAR,
                        updatedAtEpochMs = now - index * 1_000L,
                    )
                },
            )
            watch.dao.upsert(
                ActiveTimerEntity(
                    timerId = "t-old-tomb",
                    label = "Old",
                    originalDurationMs = 10_000L,
                    remainingMs = 0L,
                    endTimeEpochMs = null,
                    status = TimerStatus.DISMISSED,
                    originDevice = DeviceOrigin.WEAR,
                    updatedAtEpochMs = now - retention - 1_000L,
                ),
            )

            val remoteTimers = listOf(
                ActiveTimerEntity(
                    timerId = "t-term",
                    label = "Ring",
                    originalDurationMs = 10_000L,
                    remainingMs = 0L,
                    endTimeEpochMs = null,
                    status = TimerStatus.DISMISSED,
                    originDevice = DeviceOrigin.PHONE,
                    updatedAtEpochMs = now - 5_000L,
                ),
                ActiveTimerEntity(
                    timerId = "t-old-tomb",
                    label = "Old",
                    originalDurationMs = 10_000L,
                    remainingMs = 5_000L,
                    endTimeEpochMs = now + 5_000L,
                    status = TimerStatus.RUNNING,
                    originDevice = DeviceOrigin.PHONE,
                    updatedAtEpochMs = now - retention - 5_000L,
                ),
                ActiveTimerEntity(
                    timerId = "t-past-due",
                    label = "PastDue",
                    originalDurationMs = 10_000L,
                    remainingMs = 10_000L,
                    endTimeEpochMs = now - 2_000L,
                    status = TimerStatus.RUNNING,
                    originDevice = DeviceOrigin.PHONE,
                    updatedAtEpochMs = now - 12_000L,
                ),
            )

            val result = watch.controller.reconcileRemoteSnapshot(remoteTimers)
            assertEquals(1, result.prunedTombstoneCount)
            assertEquals(TimerStatus.DISMISSED, watch.dao.getById("t-term")?.status)
            assertNull(watch.dao.getById("t-old-tomb"))
            assertEquals(TimerStatus.RINGING, watch.dao.getById("t-past-due")?.status)
            assertNotNull(watch.ringing.recoveryCalls.singleOrNull())
            assertEquals("t-past-due", watch.ringing.recoveryCalls.single().timerId)
            assertEquals(1, watch.ringing.recoveryCalls.single().totalRingingCount)
        }
}
