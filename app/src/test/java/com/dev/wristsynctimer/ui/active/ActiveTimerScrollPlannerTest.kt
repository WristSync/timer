package com.dev.wristsynctimer.ui.active

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveTimerScrollPlannerTest {

    @Test
    fun initialLoadAndUnchangedListReturnNone() {
        assertEquals(
            ActiveTimerScrollDecision(ActiveTimerScrollActionType.NONE),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = null,
                currentActiveIds = listOf("a"),
                headerItemCount = 0,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
            ),
        )
        assertEquals(
            ActiveTimerScrollDecision(ActiveTimerScrollActionType.NONE),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("a", "b"),
                currentActiveIds = listOf("a", "b"),
                headerItemCount = 0,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
            ),
        )
        assertEquals(
            ActiveTimerScrollDecision(ActiveTimerScrollActionType.NONE),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("a"),
                currentActiveIds = emptyList(),
                headerItemCount = 0,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
            ),
        )
    }

    @Test
    fun newTimerInsertedAtTopWhileAnchoredSnapsToHeaderIndex() {
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.SNAP_TO_INDEX,
                targetLazyIndex = 0,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("long"),
                currentActiveIds = listOf("short", "long"),
                headerItemCount = 0,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
            ),
        )
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.SNAP_TO_INDEX,
                targetLazyIndex = 1,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("long"),
                currentActiveIds = listOf("short", "long"),
                headerItemCount = 1,
                firstVisibleItemIndex = 1,
                firstVisibleItemScrollOffset = 0,
            ),
        )
    }

    @Test
    fun newTimerInsertedAtTopWithBannerVisibleRevealsTargetIndex() {
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.REVEAL_INDEX,
                targetLazyIndex = 1,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("long"),
                currentActiveIds = listOf("short", "long"),
                headerItemCount = 1,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
            ),
        )
    }

    @Test
    fun newTimerInsertedWhileScrolledDownOrAtLaterIndexRevealsTargetIndex() {
        // Restarting from scrolled-down Recent section.
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.REVEAL_INDEX,
                targetLazyIndex = 0,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("a"),
                currentActiveIds = listOf("new", "a"),
                headerItemCount = 0,
                firstVisibleItemIndex = 4,
                firstVisibleItemScrollOffset = 20,
            ),
        )
        // Slightly scrolled top.
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.REVEAL_INDEX,
                targetLazyIndex = 0,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("a"),
                currentActiveIds = listOf("new", "a"),
                headerItemCount = 0,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 24,
            ),
        )
        // Longer timer added below existing running timer.
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.REVEAL_INDEX,
                targetLazyIndex = 2,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("short"),
                currentActiveIds = listOf("short", "long"),
                headerItemCount = 1,
                firstVisibleItemIndex = 1,
                firstVisibleItemScrollOffset = 0,
            ),
        )
    }

    @Test
    fun emptyListToFirstTimerSnapsWhenAtTopAndRevealsWhenScrolledDown() {
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.SNAP_TO_INDEX,
                targetLazyIndex = 0,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = emptyList(),
                currentActiveIds = listOf("first"),
                headerItemCount = 0,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
            ),
        )
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.REVEAL_INDEX,
                targetLazyIndex = 1,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = emptyList(),
                currentActiveIds = listOf("first"),
                headerItemCount = 1,
                firstVisibleItemIndex = 2,
                firstVisibleItemScrollOffset = 50,
            ),
        )
    }

    @Test
    fun reorderedTopTimerSnapsWhenAnchoredAtTopAndDoesNotHijackWhenScrolledDown() {
        assertEquals(
            ActiveTimerScrollDecision(
                action = ActiveTimerScrollActionType.SNAP_TO_INDEX,
                targetLazyIndex = 0,
            ),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("a", "b"),
                currentActiveIds = listOf("b", "a"),
                headerItemCount = 0,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
            ),
        )
        assertEquals(
            ActiveTimerScrollDecision(ActiveTimerScrollActionType.NONE),
            ActiveTimerScrollPlanner.plan(
                previousActiveIds = listOf("a", "b"),
                currentActiveIds = listOf("b", "a"),
                headerItemCount = 0,
                firstVisibleItemIndex = 1,
                firstVisibleItemScrollOffset = 10,
            ),
        )
    }

    @Test
    fun isTargetIndexFullyVisibleAccountsForViewportBoundsAndBottomFabPadding() {
        val visibleItems = listOf(
            VisibleItemBounds(index = 0, offset = -10, size = 200),
            VisibleItemBounds(index = 1, offset = 200, size = 300),
            VisibleItemBounds(index = 2, offset = 520, size = 320),
        )
        // Partially clipped at the top edge.
        assertFalse(
            ActiveTimerScrollPlanner.isTargetIndexFullyVisible(
                targetIndex = 0,
                visibleItems = visibleItems,
                viewportStartOffset = 0,
                viewportEndOffset = 900,
                afterContentPadding = 100,
            ),
        )
        // Fully inside usable area [0, 800].
        assertTrue(
            ActiveTimerScrollPlanner.isTargetIndexFullyVisible(
                targetIndex = 1,
                visibleItems = visibleItems,
                viewportStartOffset = 0,
                viewportEndOffset = 900,
                afterContentPadding = 100,
            ),
        )
        // Extends into bottom FAB content padding (520 + 320 = 840 > 800).
        assertFalse(
            ActiveTimerScrollPlanner.isTargetIndexFullyVisible(
                targetIndex = 2,
                visibleItems = visibleItems,
                viewportStartOffset = 0,
                viewportEndOffset = 900,
                afterContentPadding = 100,
            ),
        )
        // Off-screen index.
        assertFalse(
            ActiveTimerScrollPlanner.isTargetIndexFullyVisible(
                targetIndex = 3,
                visibleItems = visibleItems,
                viewportStartOffset = 0,
                viewportEndOffset = 900,
                afterContentPadding = 100,
            ),
        )
    }
}
