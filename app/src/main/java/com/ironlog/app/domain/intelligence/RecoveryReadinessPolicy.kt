package com.ironlog.app.domain.intelligence

/** Shared display bands for an unvalidated workload estimate, never medical clearance. */
object RecoveryReadinessPolicy {
    const val READY = 85
    const val RECOVERING = 65
    const val HISTORY_HOURS = 336.0
    fun state(score: Int): String = when {
        score >= READY -> "ready"
        score >= RECOVERING -> "recovering"
        else -> "fatigued"
    }
}
