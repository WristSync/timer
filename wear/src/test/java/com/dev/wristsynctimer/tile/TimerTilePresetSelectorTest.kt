package com.dev.wristsynctimer.tile

import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerTilePresetSelectorTest {

    @Test
    fun returnsEmptySelectionWhenNoPresetsExist() {
        val result = TimerTilePresetSelector.selectPresetsForTile(emptyList())
        assertTrue(result.presets.isEmpty())
        assertFalse(result.showingFavoritesOnly)
    }

    @Test
    fun prefersFavoritesOnlyAndCapsAtFourDeterministically() {
        val presets = listOf(
            TimerPresetEntity("p1", "Soup", 600_000L, isFavorite = false, updatedAtEpochMs = 50L),
            TimerPresetEntity("p2", "Tea", 180_000L, isFavorite = true, updatedAtEpochMs = 10L),
            TimerPresetEntity("p3", "Eggs", 420_000L, isFavorite = true, updatedAtEpochMs = 20L),
            TimerPresetEntity("p4", "Coffee", 240_000L, isFavorite = true, updatedAtEpochMs = 30L),
            TimerPresetEntity("p5", "Pasta", 540_000L, isFavorite = true, updatedAtEpochMs = 40L),
            TimerPresetEntity("p6", "Laundry", 2_700_000L, isFavorite = true, updatedAtEpochMs = 15L),
        )

        val result = TimerTilePresetSelector.selectPresetsForTile(presets)
        assertTrue(result.showingFavoritesOnly)
        assertEquals(listOf("p4", "p3", "p6", "p5"), result.presets.map { it.presetId })
    }

    @Test
    fun fallsBackToTopPresetsWhenNoFavoritesAreStarred() {
        val presets = listOf(
            TimerPresetEntity("p1", "Rice", 900_000L, isFavorite = false, updatedAtEpochMs = 10L),
            TimerPresetEntity("p2", "Bread", 1_800_000L, isFavorite = false, updatedAtEpochMs = 20L),
            TimerPresetEntity("p3", "Tea", 180_000L, isFavorite = false, updatedAtEpochMs = 30L),
            TimerPresetEntity("p4", "Eggs", 420_000L, isFavorite = false, updatedAtEpochMs = 40L),
            TimerPresetEntity("p5", "Noodles", 300_000L, isFavorite = false, updatedAtEpochMs = 50L),
        )

        val result = TimerTilePresetSelector.selectPresetsForTile(presets)
        assertFalse(result.showingFavoritesOnly)
        assertEquals(listOf("p2", "p4", "p5", "p1"), result.presets.map { it.presetId })
    }

    @Test
    fun handlesDuplicateLabelsByUpdatedTimeThenId() {
        val presets = listOf(
            TimerPresetEntity("id-b", "Laundry", 1_800_000L, isFavorite = true, updatedAtEpochMs = 100L),
            TimerPresetEntity("id-a", "Laundry", 2_700_000L, isFavorite = true, updatedAtEpochMs = 200L),
            TimerPresetEntity("id-c", "Laundry", 3_600_000L, isFavorite = true, updatedAtEpochMs = 100L),
        )

        val result = TimerTilePresetSelector.selectPresetsForTile(presets)
        assertTrue(result.showingFavoritesOnly)
        assertEquals(listOf("id-a", "id-b", "id-c"), result.presets.map { it.presetId })
    }
}
