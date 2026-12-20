package com.dev.wristsynctimer.tile

import android.content.ComponentName
import android.content.Context
import androidx.wear.protolayout.ActionBuilders.booleanExtra
import androidx.wear.protolayout.ActionBuilders.launchAction
import androidx.wear.protolayout.ActionBuilders.stringExtra
import androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.ButtonDefaults.filledButtonColors
import androidx.wear.protolayout.material3.ButtonGroupDefaults
import androidx.wear.protolayout.material3.CardDefaults.filledTonalCardColors
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textDataCard
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.wear.tiles.tooling.preview.Preview
import androidx.wear.tiles.tooling.preview.TilePreviewData
import androidx.wear.tooling.preview.devices.WearDevices
import com.dev.wristsynctimer.R
import com.dev.wristsynctimer.WristSyncWearApplication
import com.dev.wristsynctimer.presentation.MainActivity
import com.dev.wristsynctimer.presentation.WearIntentContracts
import com.dev.wristsynctimer.shared.R as SharedR
import com.dev.wristsynctimer.shared.database.TimerPresetEntity
import com.dev.wristsynctimer.shared.timer.TimerTimeFormatter
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future

/**
 * Wear OS Tile surfacing favorite saved presets (falling back to top presets when none are
 * starred) for one-tap start, plus a bottom edge button to open the ad-hoc timer launcher.
 */
class TimerPresetsTileService : TileService() {
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest,
    ): ListenableFuture<TileBuilders.Tile> = serviceScope.future {
        val container = (application as WristSyncWearApplication).container
        val allPresets = container.timerPresetDao.getAllPresets()
        val selection = TimerTilePresetSelector.selectPresetsForTile(allPresets)
        val root = buildPresetsTileLayout(
            context = this@TimerPresetsTileService,
            deviceConfiguration = requestParams.deviceConfiguration,
            selection = selection,
        )
        TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
            .build()
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> = serviceScope.future {
        ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    internal companion object {
        const val RESOURCES_VERSION: String = "1"
    }
}

internal fun buildPresetsTileLayout(
    context: Context,
    deviceConfiguration: DeviceParameters,
    selection: TilePresetSelection,
): LayoutElementBuilders.LayoutElement {
    val mainActivityComponent = ComponentName(context, MainActivity::class.java)
    val defaultLabel = context.getString(SharedR.string.timer_default_label)
    val titleText = context.getString(
        if (selection.showingFavoritesOnly) {
            R.string.tile_presets_title_favorites
        } else {
            R.string.tile_presets_title_all
        },
    )
    val quickTimerLabel = context.getString(R.string.tile_presets_quick_timer)
    val openAdHocClickable = clickable(
        action = launchAction(
            mainActivityComponent,
            mapOf(WearIntentContracts.EXTRA_OPEN_AD_HOC to booleanExtra(true)),
        ),
    )

    return materialScope(
        context = context,
        deviceConfiguration = deviceConfiguration,
        allowDynamicTheme = true,
    ) {
        primaryLayout(
            titleSlot = {
                text(
                    text = titleText.layoutString,
                    typography = Typography.TITLE_SMALL,
                )
            },
            mainSlot = {
                buildPresetsMainSlot(
                    presets = selection.presets,
                    context = context,
                    mainActivityComponent = mainActivityComponent,
                    defaultLabel = defaultLabel,
                )
            },
            bottomSlot = {
                textEdgeButton(
                    onClick = openAdHocClickable,
                    colors = filledButtonColors(),
                ) {
                    text(quickTimerLabel.layoutString)
                }
            },
        )
    }
}

private fun MaterialScope.buildPresetsMainSlot(
    presets: List<TimerPresetEntity>,
    context: Context,
    mainActivityComponent: ComponentName,
    defaultLabel: String,
): LayoutElementBuilders.LayoutElement = when (presets.size) {
    0 -> {
        val emptyTitle = context.getString(R.string.tile_presets_empty_title)
        val emptySubtitle = context.getString(R.string.tile_presets_empty_subtitle)
        textDataCard(
            onClick = clickable(action = launchAction(mainActivityComponent)),
            title = { text(emptyTitle.layoutString) },
            content = { text(emptySubtitle.layoutString, maxLines = 1) },
            width = expand(),
            height = expand(),
            colors = filledTonalCardColors(),
            modifier = LayoutModifier.contentDescription("$emptyTitle, $emptySubtitle"),
        )
    }
    1 -> presetTileCard(
        preset = presets.first(),
        mainActivityComponent = mainActivityComponent,
        defaultLabel = defaultLabel,
    )
    2 -> buttonGroup(width = expand(), height = expand()) {
        for (preset in presets) {
            buttonGroupItem {
                presetTileCard(
                    preset = preset,
                    mainActivityComponent = mainActivityComponent,
                    defaultLabel = defaultLabel,
                )
            }
        }
    }
    else -> {
        val firstRow = presets.take(2)
        val secondRow = presets.drop(2)
        LayoutElementBuilders.Column.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .addContent(
                buttonGroup(width = expand(), height = expand()) {
                    for (preset in firstRow) {
                        buttonGroupItem {
                            presetTileCard(
                                preset = preset,
                                mainActivityComponent = mainActivityComponent,
                                defaultLabel = defaultLabel,
                            )
                        }
                    }
                },
            )
            .addContent(ButtonGroupDefaults.DEFAULT_SPACER_BETWEEN_BUTTON_GROUPS)
            .addContent(
                buttonGroup(width = expand(), height = expand()) {
                    for (preset in secondRow) {
                        buttonGroupItem {
                            presetTileCard(
                                preset = preset,
                                mainActivityComponent = mainActivityComponent,
                                defaultLabel = defaultLabel,
                            )
                        }
                    }
                },
            )
            .build()
    }
}

private fun MaterialScope.presetTileCard(
    preset: TimerPresetEntity,
    mainActivityComponent: ComponentName,
    defaultLabel: String,
): LayoutElementBuilders.LayoutElement {
    val label = preset.label.ifBlank { defaultLabel }
    val formattedDuration = TimerTimeFormatter.formatDuration(preset.durationMs)
    return textDataCard(
        onClick = clickable(
            action = launchAction(
                mainActivityComponent,
                mapOf(WearIntentContracts.EXTRA_START_PRESET_ID to stringExtra(preset.presetId)),
            ),
        ),
        title = { text(formattedDuration.layoutString) },
        content = { text(label.layoutString, maxLines = 1) },
        width = expand(),
        height = expand(),
        colors = filledTonalCardColors(),
        modifier = LayoutModifier.contentDescription("$label, $formattedDuration"),
    )
}

@Preview(device = WearDevices.LARGE_ROUND, name = "Favorite Timers Tile")
internal fun TimerPresetsTilePreview(context: Context): TilePreviewData = TilePreviewData { request ->
    val previewPresets = listOf(
        TimerPresetEntity("p1", "Tea", 180_000L, isFavorite = true, updatedAtEpochMs = 1L),
        TimerPresetEntity("p2", "Eggs", 420_000L, isFavorite = true, updatedAtEpochMs = 2L),
        TimerPresetEntity("p3", "Pasta", 540_000L, isFavorite = true, updatedAtEpochMs = 3L),
        TimerPresetEntity("p4", "Laundry", 2_700_000L, isFavorite = true, updatedAtEpochMs = 4L),
    )
    val root = buildPresetsTileLayout(
        context = context,
        deviceConfiguration = request.deviceConfiguration,
        selection = TilePresetSelection(
            presets = previewPresets,
            showingFavoritesOnly = true,
        ),
    )
    TileBuilders.Tile.Builder()
        .setResourcesVersion(TimerPresetsTileService.RESOURCES_VERSION)
        .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
        .build()
}
