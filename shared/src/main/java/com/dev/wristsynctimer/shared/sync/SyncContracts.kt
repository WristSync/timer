package com.dev.wristsynctimer.shared.sync

/**
 * Wear OS Data Layer capability, path, and DataMap key contracts shared by `:app` and `:wear`.
 */
object SyncContracts {
    const val CAPABILITY_NODE = "wristsync_timer_node"

    const val PATH_TIMER_ACTION = "/timer/action"
    const val PATH_TIMER_STATE = "/timer/state"
    const val PATH_PRESETS_SNAPSHOT = "/presets/snapshot"
    const val PATH_SOUND_ASSET_PREFIX = "/sound/asset/"

    const val SOUNDS_DIR_NAME = "sounds"
    const val SNAPSHOT_SCHEMA_VERSION = 1

    object DataKeys {
        const val PAYLOAD_JSON = "payload_json"
        const val UPDATED_AT_EPOCH_MS = "updated_at_epoch_ms"
        const val SOUND_ID = "sound_id"
        const val SOUND_DISPLAY_NAME = "sound_display_name"
        const val SOUND_FILE_NAME = "sound_file_name"
        const val SOUND_SHA256 = "sound_sha256"
        const val SOUND_ASSET = "sound_asset"
    }

    /**
     * Builds the DataClient path `/sound/asset/<soundId>` for syncing a custom `.mp3` asset.
     */
    fun soundAssetPath(soundId: String): String {
        require(soundId.isNotBlank()) { "soundId must not be blank" }
        require(!soundId.contains('/')) { "soundId must not contain '/'" }
        return "$PATH_SOUND_ASSET_PREFIX$soundId"
    }

    /**
     * Extracts `<soundId>` from a `/sound/asset/<soundId>` path, or returns `null` if invalid.
     */
    fun extractSoundIdFromAssetPath(path: String): String? {
        if (!path.startsWith(PATH_SOUND_ASSET_PREFIX)) return null
        val soundId = path.removePrefix(PATH_SOUND_ASSET_PREFIX)
        if (soundId.isBlank() || soundId.contains('/')) return null
        return soundId
    }
}
