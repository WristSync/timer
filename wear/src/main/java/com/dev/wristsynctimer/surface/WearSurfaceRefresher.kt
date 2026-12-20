package com.dev.wristsynctimer.surface

import android.content.ComponentName
import android.content.Context
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.dev.wristsynctimer.complication.TimerComplicationDataSourceService
import com.dev.wristsynctimer.tile.TimerPresetsTileService

/**
 * Triggers refreshes of Wear OS system surfaces (Tile and Watch Face Complication).
 */
interface WearSurfaceRefresher {
    fun requestTileUpdate()
    fun requestComplicationUpdate()
}

class DefaultWearSurfaceRefresher(context: Context) : WearSurfaceRefresher {
    private val appContext: Context = context.applicationContext

    override fun requestTileUpdate() {
        runCatching {
            TileService.getUpdater(appContext).requestUpdate(TimerPresetsTileService::class.java)
        }
    }

    override fun requestComplicationUpdate() {
        runCatching {
            ComplicationDataSourceUpdateRequester.create(
                appContext,
                ComponentName(appContext, TimerComplicationDataSourceService::class.java),
            ).requestUpdateAll()
        }
    }
}
