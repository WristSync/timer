package com.dev.wristsynctimer.ui.active

internal enum class ActiveTimerScrollActionType {
    NONE,
    SNAP_TO_INDEX,
    REVEAL_INDEX,
}

internal data class ActiveTimerScrollDecision(
    val action: ActiveTimerScrollActionType = ActiveTimerScrollActionType.NONE,
    val targetLazyIndex: Int = 0,
)

internal data class VisibleItemBounds(
    val index: Int,
    val offset: Int,
    val size: Int,
)

internal object ActiveTimerScrollPlanner {
    fun plan(
        previousActiveIds: List<String>?,
        currentActiveIds: List<String>,
        headerItemCount: Int,
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
    ): ActiveTimerScrollDecision {
        if (previousActiveIds == null ||
            currentActiveIds.isEmpty() ||
            previousActiveIds == currentActiveIds
        ) {
            return ActiveTimerScrollDecision(ActiveTimerScrollActionType.NONE)
        }

        val previousSet = previousActiveIds.toSet()
        val firstAddedActiveIndex = currentActiveIds.indexOfFirst { it !in previousSet }
        val firstActiveChanged = currentActiveIds.firstOrNull() != previousActiveIds.firstOrNull()
        val isAnchoredToFirstActiveTimer =
            firstVisibleItemIndex == headerItemCount && firstVisibleItemScrollOffset == 0

        return when {
            firstAddedActiveIndex >= 0 -> {
                val targetLazyIndex = headerItemCount + firstAddedActiveIndex
                if (firstAddedActiveIndex == 0 && isAnchoredToFirstActiveTimer) {
                    ActiveTimerScrollDecision(
                        action = ActiveTimerScrollActionType.SNAP_TO_INDEX,
                        targetLazyIndex = headerItemCount,
                    )
                } else {
                    ActiveTimerScrollDecision(
                        action = ActiveTimerScrollActionType.REVEAL_INDEX,
                        targetLazyIndex = targetLazyIndex,
                    )
                }
            }
            firstActiveChanged && isAnchoredToFirstActiveTimer -> {
                ActiveTimerScrollDecision(
                    action = ActiveTimerScrollActionType.SNAP_TO_INDEX,
                    targetLazyIndex = headerItemCount,
                )
            }
            else -> ActiveTimerScrollDecision(ActiveTimerScrollActionType.NONE)
        }
    }

    fun isTargetIndexFullyVisible(
        targetIndex: Int,
        visibleItems: List<VisibleItemBounds>,
        viewportStartOffset: Int,
        viewportEndOffset: Int,
        afterContentPadding: Int,
    ): Boolean {
        val item = visibleItems.firstOrNull { it.index == targetIndex } ?: return false
        val usableEndOffset = (viewportEndOffset - afterContentPadding).coerceAtLeast(viewportStartOffset)
        return item.offset >= viewportStartOffset && item.offset + item.size <= usableEndOffset
    }
}
