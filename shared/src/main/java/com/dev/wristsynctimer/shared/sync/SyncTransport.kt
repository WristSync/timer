package com.dev.wristsynctimer.shared.sync

import java.io.File
import java.io.InputStream

/**
 * Decoded metadata and raw JSON for an active-timer snapshot stored in the Data Layer.
 */
data class RemoteTimerSnapshotItem(
    val sourceNodeId: String?,
    val payloadJson: String,
    val updatedAtEpochMs: Long,
)

/**
 * Decoded metadata and raw JSON for a phone-authored preset snapshot stored in the Data Layer.
 */
data class RemotePresetSnapshotItem(
    val sourceNodeId: String?,
    val payloadJson: String,
    val updatedAtEpochMs: Long,
)

/**
 * Metadata carried alongside a custom `.mp3` asset at `/sound/asset/<soundId>`.
 */
data class RemoteSoundAssetMetadata(
    val sourceNodeId: String?,
    val soundId: String,
    val displayName: String,
    val localFileName: String,
    val sha256: String,
    val updatedAtEpochMs: Long,
    val hasAsset: Boolean,
)

/**
 * Deferred reader for a Data Layer `Asset` so receivers can check `sha256` before opening a
 * stream or transferring bytes.
 */
interface SoundAssetReader {
    suspend fun <T> read(block: (InputStream) -> T): T?
}

/**
 * Incoming custom sound metadata paired with an optional lazy [SoundAssetReader].
 */
data class IncomingSoundAsset(
    val metadata: RemoteSoundAssetMetadata,
    val assetReader: SoundAssetReader?,
)

/**
 * Platform-agnostic boundary over Wear OS Data Layer (`CapabilityClient`, `MessageClient`,
 * `DataClient`, `NodeClient`) so sync engines and preset/sound controllers stay unit-testable.
 */
interface SyncTransport {
    suspend fun getLocalNodeId(): String?
    suspend fun getReachablePeerNodeIds(): Set<String>
    suspend fun sendTimerAction(payloadBytes: ByteArray): Int
    suspend fun putTimerStateSnapshot(payloadJson: String, updatedAtEpochMs: Long): Boolean
    suspend fun getRemoteTimerStateSnapshots(): List<RemoteTimerSnapshotItem>
    suspend fun putPresetSnapshot(payloadJson: String, updatedAtEpochMs: Long): Boolean
    suspend fun getRemotePresetSnapshots(): List<RemotePresetSnapshotItem>
    suspend fun putSoundAsset(
        soundId: String,
        displayName: String,
        localFileName: String,
        sha256: String,
        updatedAtEpochMs: Long,
        file: File,
    ): Boolean

    suspend fun deleteSoundAsset(soundId: String): Boolean
    suspend fun getLocalPublishedSoundAssetDigests(): Map<String, String>
    suspend fun getRemoteSoundAssets(): List<IncomingSoundAsset>
}
