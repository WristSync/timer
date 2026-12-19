package com.dev.wristsynctimer.shared.model

import kotlinx.serialization.Serializable

/**
 * Lifecycle state of an active or tombstoned timer.
 */
@Serializable
enum class TimerStatus {
    RUNNING,
    PAUSED,
    RINGING,
    DISMISSED,
    CANCELLED;

    /**
     * Returns `true` for tombstone states (`DISMISSED`, `CANCELLED`) that always beat active
     * states during conflict resolution and are pruned after 48 hours.
     */
    val isTerminal: Boolean
        get() = this == DISMISSED || this == CANCELLED

    /**
     * Returns `true` for live states (`RUNNING`, `PAUSED`, `RINGING`).
     */
    val isActive: Boolean
        get() = !isTerminal
}
