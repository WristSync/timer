package com.dev.wristsynctimer.tile

import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import java.util.Locale

data class TilePresetSelection(
    val presets: List<TimerPresetEntity>,
    val showingFavoritesOnly: Boolean,
)

/**
 * Pure selection logic for the Wear OS Timers Tile: prefers favorite presets (`isFavorite = true`)
 * and falls back to top saved presets when none are starred, capped at [MAX_TILE_PRESETS].
 */
object TimerTilePresetSelector {
    const val MAX_TILE_PRESETS: Int = 4

    private val presetComparator = compareBy<TimerPresetEntity>(
        { it.label.lowercase(Locale.ROOT) },
        { -it.updatedAtEpochMs },
        { it.presetId },
    )

    fun selectPresetsForTile(
        allPresets: List<TimerPresetEntity>,
        maxCount: Int = MAX_TILE_PRESETS,
    ): TilePresetSelection {
        val safeMax = maxCount.coerceAtLeast(0)
        val favorites = allPresets.filter { it.isFavorite }
        return if (favorites.isNotEmpty()) {
            TilePresetSelection(
                presets = favorites.sortedWith(presetComparator).take(safeMax),
                showingFavoritesOnly = true,
            )
        } else {
            TilePresetSelection(
                presets = allPresets.sortedWith(presetComparator).take(safeMax),
                showingFavoritesOnly = false,
            )
        }
    }
}
