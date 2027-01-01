package com.ironlog.app.navigation

/** Accumulates same-direction touch scroll in dp. Negative deltas move deeper into content. */
internal class TabBarScrollState {
    private var compact = false
    private var travel = 0f

    fun scrollBy(delta: Float): Boolean {
        if (delta == 0f || !delta.isFinite()) return compact
        if ((travel < 0f) != (delta < 0f)) travel = 0f
        travel += delta
        if (!compact && travel <= -32f || compact && travel >= 16f) {
            compact = !compact
            travel = 0f
        }
        return compact
    }

    fun reset() {
        compact = false
        travel = 0f
    }
}
