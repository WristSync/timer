package com.dev.wristsynctimer.shared.sync

import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.NodeClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.PutDataRequest
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Google Play services Wearable Data Layer implementation of [SyncTransport] shared by `:app` and
 * `:wear`.
 */
class PlayServicesWearableSyncTransport(
    private val capabilityClient: CapabilityClient,
    private val messageClient: MessageClient,
    private val dataClient: DataClient,
    private val nodeClient: NodeClient,
) : SyncTransport {

    @Volatile
    private var cachedLocalNodeId: String? = null

    override suspend fun getLocalNodeId(): String? = withContext(Dispatchers.IO) {
        cachedLocalNodeId?.let { return@withContext it }
        try {
            val id = nodeClient.localNode.await().id.takeIf { it.isNotBlank() }
            if (id != null) {
                cachedLocalNodeId = id
            }
            id
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to resolve local Wearable node ID", e)
            null
        }
    }

    override suspend fun getReachablePeerNodeIds(): Set<String> = withContext(Dispatchers.IO) {
        try {
            val localId = getLocalNodeId()
            val capabilityInfo = capabilityClient
                .getCapability(SyncContracts.CAPABILITY_NODE, CapabilityClient.FILTER_REACHABLE)
                .await()
            capabilityInfo.nodes
                .mapNotNull { node ->
                    node.id.takeIf { it.isNotBlank() && it != localId }
                }
                .toSet()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to query reachable peers for ${SyncContracts.CAPABILITY_NODE}", e)
            emptySet()
        }
    }

    override suspend fun sendTimerAction(payloadBytes: ByteArray): Int =
        withContext(Dispatchers.IO) {
            val peerIds = getReachablePeerNodeIds()
            var sentCount = 0
            for (nodeId in peerIds) {
                try {
                    messageClient
                        .sendMessage(nodeId, SyncContracts.PATH_TIMER_ACTION, payloadBytes)
                        .await()
                    sentCount += 1
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Failed to send timer action to node $nodeId", e)
                }
            }
            sentCount
        }

    override suspend fun putTimerStateSnapshot(
        payloadJson: String,
        updatedAtEpochMs: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = PutDataMapRequest.create(SyncContracts.PATH_TIMER_STATE).apply {
                dataMap.putString(SyncContracts.DataKeys.PAYLOAD_JSON, payloadJson)
                dataMap.putLong(SyncContracts.DataKeys.UPDATED_AT_EPOCH_MS, updatedAtEpochMs)
            }.setUrgent().asPutDataRequest()
            dataClient.putDataItem(request).await()
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to publish timer state snapshot", e)
            false
        }
    }

    override suspend fun getRemoteTimerStateSnapshots(): List<RemoteTimerSnapshotItem> =
        withContext(Dispatchers.IO) {
            try {
                val localId = getLocalNodeId()
                val buffer = dataClient
                    .getDataItems(
                        wildcardUri(SyncContracts.PATH_TIMER_STATE),
                        DataClient.FILTER_LITERAL,
                    )
                    .await()
                try {
                    val items = mutableListOf<RemoteTimerSnapshotItem>()
                    for (item in buffer) {
                        val sourceNodeId = item.uri.host
                        if (localId != null && sourceNodeId == localId) continue
                        val dataMap = DataMapItem.fromDataItem(item).dataMap
                        val json = dataMap.getString(SyncContracts.DataKeys.PAYLOAD_JSON)
                        if (json.isNullOrBlank()) continue
                        val updatedAt = dataMap.getLong(SyncContracts.DataKeys.UPDATED_AT_EPOCH_MS)
                        items.add(
                            RemoteTimerSnapshotItem(
                                sourceNodeId = sourceNodeId,
                                payloadJson = json,
                                updatedAtEpochMs = updatedAt,
                            ),
                        )
                    }
                    items
                } finally {
                    buffer.release()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed to fetch remote timer state snapshots", e)
                emptyList()
            }
        }

    override suspend fun putPresetSnapshot(
        payloadJson: String,
        updatedAtEpochMs: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = PutDataMapRequest.create(SyncContracts.PATH_PRESETS_SNAPSHOT).apply {
                dataMap.putString(SyncContracts.DataKeys.PAYLOAD_JSON, payloadJson)
                dataMap.putLong(SyncContracts.DataKeys.UPDATED_AT_EPOCH_MS, updatedAtEpochMs)
            }.setUrgent().asPutDataRequest()
            dataClient.putDataItem(request).await()
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to publish preset snapshot", e)
            false
        }
    }

    override suspend fun getRemotePresetSnapshots(): List<RemotePresetSnapshotItem> =
        withContext(Dispatchers.IO) {
            try {
                val localId = getLocalNodeId()
                val buffer = dataClient
                    .getDataItems(
                        wildcardUri(SyncContracts.PATH_PRESETS_SNAPSHOT),
                        DataClient.FILTER_LITERAL,
                    )
                    .await()
                try {
                    val items = mutableListOf<RemotePresetSnapshotItem>()
                    for (item in buffer) {
                        val sourceNodeId = item.uri.host
                        if (localId != null && sourceNodeId == localId) continue
                        val dataMap = DataMapItem.fromDataItem(item).dataMap
                        val json = dataMap.getString(SyncContracts.DataKeys.PAYLOAD_JSON)
                        if (json.isNullOrBlank()) continue
                        val updatedAt = dataMap.getLong(SyncContracts.DataKeys.UPDATED_AT_EPOCH_MS)
                        items.add(
                            RemotePresetSnapshotItem(
                                sourceNodeId = sourceNodeId,
                                payloadJson = json,
                                updatedAtEpochMs = updatedAt,
                            ),
                        )
                    }
                    items
                } finally {
                    buffer.release()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed to fetch remote preset snapshots", e)
                emptyList()
            }
        }

    override suspend fun putSoundAsset(
        soundId: String,
        displayName: String,
        localFileName: String,
        sha256: String,
        updatedAtEpochMs: Long,
        file: File,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile) return@withContext false
        try {
            val path = SyncContracts.soundAssetPath(soundId)
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                val asset = Asset.createFromFd(pfd)
                val request = PutDataMapRequest.create(path).apply {
                    dataMap.putString(SyncContracts.DataKeys.SOUND_ID, soundId)
                    dataMap.putString(SyncContracts.DataKeys.SOUND_DISPLAY_NAME, displayName)
                    dataMap.putString(SyncContracts.DataKeys.SOUND_FILE_NAME, localFileName)
                    dataMap.putString(SyncContracts.DataKeys.SOUND_SHA256, sha256)
                    dataMap.putLong(SyncContracts.DataKeys.UPDATED_AT_EPOCH_MS, updatedAtEpochMs)
                    dataMap.putAsset(SyncContracts.DataKeys.SOUND_ASSET, asset)
                }.setUrgent().asPutDataRequest()
                dataClient.putDataItem(request).await()
                true
            } finally {
                pfd.close()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to publish sound asset $soundId", e)
            false
        }
    }

    override suspend fun deleteSoundAsset(soundId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val path = SyncContracts.soundAssetPath(soundId)
            val uri = getLocalNodeId()?.let { nodeUri(it, path) } ?: wildcardUri(path)
            dataClient.deleteDataItems(uri, DataClient.FILTER_LITERAL).await()
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to delete sound asset $soundId", e)
            false
        }
    }

    override suspend fun getLocalPublishedSoundAssetDigests(): Map<String, String> =
        withContext(Dispatchers.IO) {
            try {
                val localId = getLocalNodeId()
                val buffer = dataClient
                    .getDataItems(
                        wildcardUri(SyncContracts.PATH_SOUND_ASSET_PREFIX),
                        DataClient.FILTER_PREFIX,
                    )
                    .await()
                try {
                    val digests = LinkedHashMap<String, String>()
                    for (item in buffer) {
                        val sourceNodeId = item.uri.host
                        if (localId != null && sourceNodeId != localId) continue
                        val path = item.uri.path ?: continue
                        val dataMap = DataMapItem.fromDataItem(item).dataMap
                        val soundId = dataMap.getString(SyncContracts.DataKeys.SOUND_ID)
                            ?.takeIf { it.isNotBlank() }
                            ?: SyncContracts.extractSoundIdFromAssetPath(path)
                            ?: continue
                        val sha256 = dataMap.getString(SyncContracts.DataKeys.SOUND_SHA256)
                            ?.takeIf { it.isNotBlank() }
                            ?: continue
                        digests[soundId] = sha256
                    }
                    digests
                } finally {
                    buffer.release()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed to inspect local published sound asset digests", e)
                emptyMap()
            }
        }

    override suspend fun getRemoteSoundAssets(): List<IncomingSoundAsset> =
        withContext(Dispatchers.IO) {
            try {
                val localId = getLocalNodeId()
                val buffer = dataClient
                    .getDataItems(
                        wildcardUri(SyncContracts.PATH_SOUND_ASSET_PREFIX),
                        DataClient.FILTER_PREFIX,
                    )
                    .await()
                try {
                    val assets = mutableListOf<IncomingSoundAsset>()
                    for (item in buffer) {
                        val sourceNodeId = item.uri.host
                        if (localId != null && sourceNodeId == localId) continue
                        extractIncomingSoundAsset(item)?.let(assets::add)
                    }
                    assets
                } finally {
                    buffer.release()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed to fetch remote sound assets", e)
                emptyList()
            }
        }

    /**
     * Synchronously extracts sound metadata and a deferred [SoundAssetReader] from a [DataItem].
     * Call inside `onDataChanged` or while the owning buffer is still open.
     */
    fun extractIncomingSoundAsset(dataItem: DataItem): IncomingSoundAsset? {
        val path = dataItem.uri.path ?: return null
        val dataMap = DataMapItem.fromDataItem(dataItem).dataMap
        val soundId = dataMap.getString(SyncContracts.DataKeys.SOUND_ID)
            ?.takeIf { it.isNotBlank() }
            ?: SyncContracts.extractSoundIdFromAssetPath(path)
            ?: return null
        val displayName = dataMap.getString(SyncContracts.DataKeys.SOUND_DISPLAY_NAME).orEmpty()
        val localFileName = dataMap.getString(SyncContracts.DataKeys.SOUND_FILE_NAME).orEmpty()
        val sha256 = dataMap.getString(SyncContracts.DataKeys.SOUND_SHA256).orEmpty()
        val updatedAtEpochMs = dataMap.getLong(SyncContracts.DataKeys.UPDATED_AT_EPOCH_MS)
        val asset = dataMap.getAsset(SyncContracts.DataKeys.SOUND_ASSET)
        val metadata = RemoteSoundAssetMetadata(
            sourceNodeId = dataItem.uri.host,
            soundId = soundId,
            displayName = displayName,
            localFileName = localFileName,
            sha256 = sha256,
            updatedAtEpochMs = updatedAtEpochMs,
            hasAsset = asset != null,
        )
        return IncomingSoundAsset(
            metadata = metadata,
            assetReader = asset?.let { safeAsset ->
                object : SoundAssetReader {
                    override suspend fun <T> read(block: (InputStream) -> T): T? =
                        readAsset(safeAsset, block)
                }
            },
        )
    }

    private suspend fun <T> readAsset(asset: Asset, block: (InputStream) -> T): T? =
        withContext(Dispatchers.IO) {
            try {
                val response = dataClient.getFdForAsset(asset).await()
                try {
                    response.inputStream.use(block)
                } finally {
                    response.release()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Failed to read asset stream from DataClient", e)
                null
            }
        }

    private fun wildcardUri(path: String): Uri = Uri.Builder()
        .scheme(PutDataRequest.WEAR_URI_SCHEME)
        .authority("*")
        .path(path)
        .build()

    private fun nodeUri(nodeId: String, path: String): Uri = Uri.Builder()
        .scheme(PutDataRequest.WEAR_URI_SCHEME)
        .authority(nodeId)
        .path(path)
        .build()

    private companion object {
        const val TAG = "WristSyncTransport"
    }
}
