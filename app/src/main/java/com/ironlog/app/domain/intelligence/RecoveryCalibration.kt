package com.ironlog.app.domain.intelligence

import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.ui.model.HistoryEntry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Bounded personalisation of the recovery heuristic. IronLog deliberately does not fit a
 * fitness-fatigue (Banister) model: its parameters are poorly identifiable from app-scale
 * logs. Instead it compares how a lift performs after a short gap (72 h or less since that
 * region was last loaded) with how it performs after a longer gap. A consistent shortfall
 * slows that region's modelled recovery; a consistent surplus speeds it up. The multiplier
 * never leaves 0.8..1.2.
 */
object ReadinessCalibrationEngine {
    const val MIN = 0.8
    const val MAX = 1.2
    const val SHORT_GAP_HOURS = 72.0
    const val MIN_SHORT_SAMPLES = 4
    const val MIN_LONG_SAMPLES = 2
    private const val LOOKBACK_DAYS = 120L

    private data class Exposure(val at: Instant, val liftKey: String, val region: String, val e1rm: Double)

    fun halfLifeMultipliers(
        history: List<HistoryEntry>,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Map<String, Double> {
        val since = now.minusSeconds(LOOKBACK_DAYS * 86_400)
        val sessions = history.mapNotNull { s -> parseHistoryInstant(s.date, zoneId)?.let { it to s } }
            .filter { (at, _) -> !at.isAfter(now) && !at.isBefore(since) }
            .sortedBy { it.first }
        // When each region was loaded (any exercise with at least a quarter of its work there).
        val regionLoads = linkedMapOf<String, MutableList<Instant>>()
        val exposures = mutableListOf<Exposure>()
        sessions.forEach { (at, session) ->
            session.exercises.forEach { ex ->
                if (ex.sets.none { TrainingSetPolicy.isValidWorkingSet(ex, it) }) return@forEach
                val regions = foldContributions(resolveContribution(ex), FINE_MUSCLE_TO_REGION)
                regions.filterValues { it >= 0.25 }.keys.forEach { regionLoads.getOrPut(it) { mutableListOf() } += at }
                val best = ex.sets.mapNotNull { TrainingSetPolicy.estimatedOneRm(ex, it) }.maxOrNull() ?: return@forEach
                val dominant = regions.maxByOrNull { it.value }?.key ?: return@forEach
                exposures += Exposure(at, ex.exerciseId.ifBlank { ex.name.lowercase() }, dominant, best)
            }
        }
        val short = linkedMapOf<String, MutableList<Double>>()
        val long = linkedMapOf<String, MutableList<Double>>()
        exposures.groupBy { it.liftKey }.values.forEach { series ->
            val ordered = series.sortedBy { it.at }.distinctBy { it.at }
            ordered.forEachIndexed { i, e ->
                if (i < 3) return@forEachIndexed
                val baseline = median(ordered.subList(i - 3, i).map { it.e1rm }) ?: return@forEachIndexed
                if (baseline <= 0.0) return@forEachIndexed
                val previousLoad = regionLoads[e.region].orEmpty().filter { it.isBefore(e.at) }.maxOrNull() ?: return@forEachIndexed
                val gapHours = (e.at.toEpochMilli() - previousLoad.toEpochMilli()) / 3_600_000.0
                val bucket = if (gapHours <= SHORT_GAP_HOURS) short else long
                bucket.getOrPut(e.region) { mutableListOf() } += e.e1rm / baseline
            }
        }
        return short.keys.mapNotNull { region ->
            val s = short[region].orEmpty()
            val l = long[region].orEmpty()
            if (s.size < MIN_SHORT_SAMPLES || l.size < MIN_LONG_SAMPLES) return@mapNotNull null
            val rel = (median(s) ?: return@mapNotNull null) / (median(l) ?: return@mapNotNull null)
            val m = when {
                rel < 0.98 -> 1.0 + (0.98 - rel) * 5.0
                rel > 1.01 -> 1.0 - (rel - 1.01) * 5.0
                else -> return@mapNotNull null
            }.coerceIn(MIN, MAX)
            region to m
        }.toMap()
    }

    private fun median(values: List<Double>): Double? {
        val v = values.filter { it.isFinite() }.sorted()
        if (v.isEmpty()) return null
        return if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2.0
    }
}

enum class HrvBaselineStatus { INSUFFICIENT, WITHIN_NORMAL, BELOW_NORMAL, ABOVE_NORMAL }

data class HrvBaseline(val status: HrvBaselineStatus, val sevenDayLnRmssd: Double?, val normalLow: Double?, val normalHigh: Double?) {
    val note: String get() = when (status) {
        HrvBaselineStatus.INSUFFICIENT -> "Not enough HRV readings for a personal range. Shown as context only."
        HrvBaselineStatus.WITHIN_NORMAL -> "7-day HRV is within your normal range. Context only; it does not change readiness."
        HrvBaselineStatus.BELOW_NORMAL -> "7-day HRV is below your normal range. Context only; consider it alongside how you feel."
        HrvBaselineStatus.ABOVE_NORMAL -> "7-day HRV is above your normal range. Context only; it does not change readiness."
    }
}

/**
 * HRV as context, never a score input. Compares the 7-day mean of ln(RMSSD) with the user's
 * own range (mean ± 0.5 SD of the prior 30 days). Evidence that HRV-guided training beats a
 * plan is small and mostly from endurance work, so this never changes readiness.
 */
object HrvBaselinePolicy {
    fun evaluate(dailyRmssdMs: Map<LocalDate, Double>, today: LocalDate): HrvBaseline {
        val ln = dailyRmssdMs.filter { (d, v) -> v.isFinite() && v in 1.0..1_000.0 && !d.isAfter(today) }
            .mapValues { ln(it.value) }
        val recent = ln.filterKeys { it.isAfter(today.minusDays(7)) }.values.toList()
        val baseline = ln.filterKeys { it.isAfter(today.minusDays(37)) && !it.isAfter(today.minusDays(7)) }.values.toList()
        if (recent.size < 3 || baseline.size < 14) return HrvBaseline(HrvBaselineStatus.INSUFFICIENT, recent.takeIf { it.isNotEmpty() }?.average(), null, null)
        val mean = baseline.average()
        val sd = sqrt(baseline.sumOf { (it - mean) * (it - mean) } / (baseline.size - 1))
        val low = mean - 0.5 * sd
        val high = mean + 0.5 * sd
        val seven = recent.average()
        val status = when {
            seven < low -> HrvBaselineStatus.BELOW_NORMAL
            seven > high -> HrvBaselineStatus.ABOVE_NORMAL
            else -> HrvBaselineStatus.WITHIN_NORMAL
        }
        return HrvBaseline(status, seven, low, high)
    }
}
