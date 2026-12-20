package com.dev.wristsynctimer.presentation

/**
 * Watch-specific Intent extras used by the Wear OS Tile and Complication to launch actions
 * inside [MainActivity].
 */
object WearIntentContracts {
    const val EXTRA_START_PRESET_ID = "com.dev.wristsynctimer.wear.extra.START_PRESET_ID"
    const val EXTRA_OPEN_AD_HOC = "com.dev.wristsynctimer.wear.extra.OPEN_AD_HOC"
}
