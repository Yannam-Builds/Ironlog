package com.ironlog.app.domain.intelligence

import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.ui.model.HistoryEntry
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

data class SessionVolumeWarning(val group: String, val referenceSets: Double, val workoutId: String, val date: String)

/**
 * Per-session diminishing returns. Reference sets count primary work as 1 and secondary as
 * 0.5 per coarse group. Above roughly 11 such sets for one group in a single session, extra
 * sets add little measurable hypertrophy, so IronLog suggests moving them to another day.
 * An estimate, never a hard limit.
 */
object SessionVolumePolicy {
    const val PLATEAU_REFERENCE_SETS = 11.0

    fun referenceSets(session: HistoryEntry): Map<String, Double> {
        val out = linkedMapOf<String, Double>()
        session.exercises.forEach { ex ->
            val n = ex.sets.count { TrainingSetPolicy.isValidWorkingSet(ex, it) }
            if (n == 0) return@forEach
            TrainingReferenceSetPolicy.credits(ex).forEach { (group, credit) ->
                out[group] = (out[group] ?: 0.0) + n * credit
            }
        }
        return out
    }

    fun warnings(session: HistoryEntry): List<SessionVolumeWarning> = referenceSets(session)
        .filterValues { it > PLATEAU_REFERENCE_SETS }
        .entries.sortedByDescending { it.value }
        .map { (group, sets) -> SessionVolumeWarning(group, sets, session.id, session.date) }

    /** Warnings for the most recent completed session in the last [days] days. */
    fun latestWarnings(
        history: List<HistoryEntry>,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        days: Long = 7,
    ): List<SessionVolumeWarning> {
        val latest = history.mapNotNull { s -> parseHistoryInstant(s.date, zoneId)?.let { s to it } }
            .filter { (_, at) -> !at.isAfter(now) && at.isAfter(now.minusSeconds(days * 86_400)) }
            .maxByOrNull { it.second }?.first ?: return emptyList()
        return warnings(latest)
    }

    fun message(warning: SessionVolumeWarning): String =
        "${warning.group}: about ${(warning.referenceSets * 2).roundToInt() / 2.0} reference sets in one session. " +
            "Past roughly ${PLATEAU_REFERENCE_SETS.roundToInt()}, extra sets add little; consider moving some to another day."
}

data class DeloadSignal(
    val suggested: Boolean,
    val reason: String,
    val affectedLifts: List<String> = emptyList(),
    val readinessChange: Int? = null,
)

/**
 * Reactive deload suggestion. In trained lifters a full week off mid-block reduced strength
 * without helping size, so IronLog never suggests full rest here. It suggests a lighter week
 * only when several lifts stall or regress at recorded effort AND estimated readiness has
 * trended down over 14 days. A calendar deload from plan rules stays separate.
 */
object DeloadSignalEngine {
    const val MIN_AFFECTED_LIFTS = 2
    const val READINESS_DROP_POINTS = 5

    fun evaluate(trends: Map<String, LiftTrend>, readinessTrend14: List<Pair<String, Int?>>): DeloadSignal {
        val known = trends.filterValues { it.state != LiftTrendState.INSUFFICIENT }
        val affected = known.filterValues { it.state == LiftTrendState.STALLED || it.state == LiftTrendState.REGRESSING }.keys.sorted()
        val change = readinessChange(readinessTrend14)
        val liftsSignal = affected.size >= MIN_AFFECTED_LIFTS && affected.size * 2 >= known.size
        val readinessSignal = change != null && change <= -READINESS_DROP_POINTS
        if (liftsSignal && readinessSignal) return DeloadSignal(
            true,
            "${affected.size} of ${known.size} tracked lifts have stalled or dropped, and estimated readiness is down " +
                "${-change!!} points over two weeks. Consider a lighter week: about a third fewer sets and stop 3 or more reps short. Full rest is not needed.",
            affected, change,
        )
        val why = when {
            known.size < MIN_AFFECTED_LIFTS -> "Not enough lifts with recorded effort to judge a deload."
            !liftsSignal -> "Most tracked lifts are still moving; no deload signal."
            change == null -> "Lifts have stalled, but there is not enough readiness history to confirm fatigue."
            else -> "Lifts have stalled but readiness is not trending down; adjust rep targets before deloading."
        }
        return DeloadSignal(false, why, affected, change)
    }

    /** Mean of the last 7 scored days minus the first 7; needs four points on each side. */
    fun readinessChange(trend: List<Pair<String, Int?>>): Int? {
        if (trend.size < 8) return null
        val half = trend.size / 2
        val early = trend.take(half).mapNotNull { it.second }
        val late = trend.drop(half).mapNotNull { it.second }
        if (early.size < 4 || late.size < 4) return null
        return (late.average() - early.average()).roundToInt()
    }

    /** Trends for every load lift trained in the last [days] days, keyed by display name. */
    fun recentTrends(
        history: List<HistoryEntry>,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        days: Long = 28,
        rirCorrection: Double = 0.0,
    ): Map<String, LiftTrend> {
        val since = now.minusSeconds(days * 86_400)
        val lifts = linkedMapOf<String, Pair<String, String>>()
        history.forEach { session ->
            val at = parseHistoryInstant(session.date, zoneId) ?: return@forEach
            if (at.isAfter(now) || at.isBefore(since)) return@forEach
            session.exercises.forEach { ex ->
                if (ex.sets.none { TrainingSetPolicy.estimatedOneRm(ex, it) != null }) return@forEach
                val key = ex.exerciseId.ifBlank { ex.name.lowercase() }
                lifts.putIfAbsent(key, ex.exerciseId to ex.name)
            }
        }
        return lifts.values.associate { (id, name) -> name to LiftTrendEngine.trend(history, id, name, now, zoneId, rirCorrection) }
    }
}
