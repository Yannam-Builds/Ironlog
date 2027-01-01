package com.ironlog.app.ui.components.map

import com.ironlog.app.domain.cardio.CardioClock

/** Display policy only; saved route evidence and recording eligibility are unchanged. */
internal object MapLocationFreshness {
    const val MAX_AGE_MS = 30_000L

    fun isCurrent(fix: CardioClock?, now: CardioClock): Boolean {
        if (fix == null || fix.bootCount < 0 || fix.bootCount != now.bootCount) return false
        if (fix.elapsedRealtimeMs < 0 || now.elapsedRealtimeMs < fix.elapsedRealtimeMs) return false
        return now.elapsedRealtimeMs - fix.elapsedRealtimeMs <= MAX_AGE_MS
    }
}
