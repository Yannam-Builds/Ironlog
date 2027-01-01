package com.ironlog.app.domain.intelligence

import com.ironlog.app.data.objectbox.CardioSessionEntity
import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.domain.training.TrackingMode
import java.time.Instant
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

@Serializable
data class ManualRecoveryInput(
    val soreness: Int = 0,
    val sleepQuality: Int = 0,
    val energy: Int = 0,
    val notes: String = "",
    val recordedAt: Long = 0L
)

data class RecoveryScore(
    val score: Int,
    val state: String,
    val explanation: String,
    val limitingRegion: String? = null,
    val hasEvidence: Boolean = true,
) {
    val scoreOrNull: Int? get() = score.takeIf { hasEvidence }
}

data class RegionWorkloadEvidence(val workoutId: String, val date: String, val exerciseName: String, val workingSets: Int, val contribution: Double,
    val exerciseRowUid: String = "", val cardioMinutes: Double? = null)
data class RecoverySnapshot(
    val readiness: Map<String, Double>,
    val workloadEvidence: Map<String, List<RegionWorkloadEvidence>>,
    val painFlags: Set<String>,
    val score: RecoveryScore,
    val bodyReadiness: Map<String, Double> = emptyMap(),
    val bodyWorkloadEvidence: Map<String, List<RegionWorkloadEvidence>> = emptyMap(),
    /** Regions whose modelled recovery was personalised from the user's own logs. */
    val calibratedRegions: Set<String> = emptySet(),
)

object RecoveryReadinessEngine {
    /**
     * GAP-20: Pain-flagged regions are forced to 0.0 readiness regardless of training load.
     * All other regions are computed normally.
     */
    fun readinessByRegion(
        history: List<HistoryEntry>,
        painFlags: Set<String> = emptySet(),
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        cardioSessions: List<CardioSessionEntity> = emptyList(),
        halfLifeMultipliers: Map<String, Double> = emptyMap(),
    ): Map<String, Double> = calculateSnapshot(history, coarseRecoveryPainRegions(painFlags), null, nowEpochMs, zoneId, false, cardioSessions, halfLifeMultipliers).readiness

    fun snapshot(
        history: List<HistoryEntry>, painFlags: Set<String> = emptySet(),
        manualInput: ManualRecoveryInput? = null,
        nowEpochMs: Long = System.currentTimeMillis(), zoneId: ZoneId = ZoneId.systemDefault(),
        cardioSessions: List<CardioSessionEntity> = emptyList(),
        halfLifeMultipliers: Map<String, Double> = emptyMap(),
    ): RecoverySnapshot {
        val coarse = calculateSnapshot(history, coarseRecoveryPainRegions(painFlags), manualInput, nowEpochMs, zoneId, false, cardioSessions, halfLifeMultipliers)
        val body = calculateSnapshot(history, bodyRecoveryPainRegions(painFlags), null, nowEpochMs, zoneId, true, cardioSessions)
        return coarse.copy(bodyReadiness = body.readiness,
            bodyWorkloadEvidence = body.workloadEvidence,
            calibratedRegions = cleanMultipliers(halfLifeMultipliers).filterValues { it != 1.0 }.keys
                .intersect(coarse.workloadEvidence.keys))
    }

    /** Past points reconstruct workload only; today's point uses exactly today's inputs. */
    fun trend14(
        history: List<HistoryEntry>, painFlags: Set<String> = emptySet(),
        manualInput: ManualRecoveryInput? = null,
        nowEpochMs: Long = System.currentTimeMillis(), zoneId: ZoneId = ZoneId.systemDefault(),
        cardioSessions: List<CardioSessionEntity> = emptyList(),
        halfLifeMultipliers: Map<String, Double> = emptyMap(),
    ): List<Pair<String, Int?>> {
        val localNow = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        return (13 downTo 0).map { daysBack ->
            val sample = localNow.minusDays(daysBack.toLong())
            // A trend point uses the overall score. The separate per-muscle projection
            // would scan the same workouts a second time without affecting that score.
            sample.toLocalDate().toString() to calculateSnapshot(history,
                painFlags = if (daysBack == 0) coarseRecoveryPainRegions(painFlags) else emptySet(),
                manualInput = if (daysBack == 0) manualInput else null,
                nowEpochMs = sample.toInstant().toEpochMilli(), zoneId = zoneId, body = false,
                cardioSessions = cardioSessions, halfLifeMultipliers = halfLifeMultipliers).score.scoreOrNull
        }
    }

    private fun calculateSnapshot(
        history: List<HistoryEntry>, painFlags: Set<String>, manualInput: ManualRecoveryInput?,
        nowEpochMs: Long, zoneId: ZoneId, body: Boolean, cardioSessions: List<CardioSessionEntity>,
        halfLifeMultipliers: Map<String, Double> = emptyMap(),
    ): RecoverySnapshot {
        val personal = if (body) emptyMap() else cleanMultipliers(halfLifeMultipliers)
        val fatigue = linkedMapOf<String, Double>()
        val knownRegions = linkedSetOf<String>()
        val evidence = linkedMapOf<String, MutableList<RegionWorkloadEvidence>>()
        history.forEachIndexed { workoutIndex, w ->
            val t = parseHistoryInstant(w.date, zoneId)?.toEpochMilli() ?: return@forEachIndexed
            // Future proof is not workload, including timestamps within a clock-skew margin.
            if (t > nowEpochMs) return@forEachIndexed
            // Legacy/imported rows may have blank IDs. Positional identities remain
            // deterministic for this snapshot and never collapse separate source rows.
            val workoutIdentity = w.id.ifBlank { "legacy-workout:$workoutIndex:${w.date}" }
            val hours = ((nowEpochMs - t).coerceAtLeast(0) / 3_600_000.0)
            if (hours > RecoveryReadinessPolicy.HISTORY_HOURS) {
                // Retain prior mapped identities as a recovered workload baseline. Old
                // sessions never contribute dose, decay, or recent exercise evidence.
                w.exercises.filter { ex -> ex.sets.any { TrainingSetPolicy.isValidWorkingSet(ex, it) } }.forEach { ex ->
                    knownRegions += (if (body) bodyRecoveryContributions(resolveContribution(ex)) else resolveRegionContribution(ex))
                        .filterValues { it.isFinite() && it > 0.0 }.keys
                }
                return@forEachIndexed
            }
            val sessionDose = mutableMapOf<String, Double>()
            val failureRegions = mutableSetOf<String>()
            val lowerCompoundRegions = mutableSetOf<String>()
            w.exercises.forEachIndexed exerciseLoop@ { exerciseIndex, ex ->
                val workingSets = ex.sets.filter { TrainingSetPolicy.isValidWorkingSet(ex, it) }
                if (workingSets.isEmpty()) return@exerciseLoop
                val rowIdentity = ex.id.ifBlank { "legacy-row:$exerciseIndex" }
                val regionFold = (if (body) bodyRecoveryContributions(resolveContribution(ex)) else resolveRegionContribution(ex)).filterValues { it.isFinite() && it > 0.0 }
                regionFold.forEach { (region, fraction) ->
                    evidence.getOrPut(region) { mutableListOf() }.add(RegionWorkloadEvidence(workoutIdentity, w.date, ex.name, workingSets.size, fraction, rowIdentity))
                }
                val exerciseFactor = exerciseRecoveryFactor(ex)
                if (exerciseFactor > 1.08 && (regionFold.containsKey("Legs") || (body && regionFold.keys.any { BODY_RECOVERY_GROUPS[it] == "Legs" }))) lowerCompoundRegions += regionFold.keys
                workingSets.forEach { set ->
                    val setFactor = setRecoveryFactor(ex, set)
                    if (isFailure(set)) failureRegions += regionFold.keys
                    regionFold.forEach { (region, fraction) ->
                        sessionDose[region] = (sessionDose[region] ?: 0.0) + fraction * setFactor * exerciseFactor
                    }
                }
            }
            if (sessionDose.isEmpty()) return@forEachIndexed

            sessionDose.forEach { (region, dose) ->
                // This map estimates local workload. Unrelated regions must not change its
                // decay. Systemic wellness remains a separate, reported check-in input.
                val halfLifeHours = (18.0 *
                    (1.0 + if (region in failureRegions) 0.28 else 0.0) *
                    (1.0 + if (region in lowerCompoundRegions) 0.12 else 0.0) *
                    (1.0 + (dose / 24.0).coerceIn(0.0, 0.30)))
                    .coerceIn(16.0, 36.0) * (personal[region] ?: 1.0)
                // Fast/slow mathematical components, not measurements of physiological
                // systems. Weights and half-lives are unvalidated product heuristics.
                val timeRemaining = 0.35 * exp(-ln(2.0) * hours / 8.0) +
                    0.65 * exp(-ln(2.0) * hours / halfLifeHours)
                // Saturating dose response prevents a single huge/imported session from
                // pinning a muscle at zero, while retaining extra fatigue from high volume.
                val initialDeficit = 1.0 - exp(-dose / 3.5)
                val remainingDeficit = initialDeficit * timeRemaining
                // Independent sessions combine probabilistically instead of adding without bound.
                val prior = fatigue[region] ?: 0.0
                fatigue[region] = 1.0 - (1.0 - prior) * (1.0 - remainingDeficit)
            }
        }
        cardioSessions.forEachIndexed { index, session ->
            if (session.status != "COMPLETED") return@forEachIndexed
            val cardioModel = cardioRecoveryModel(session.sport) ?: return@forEachIndexed
            val ended = session.endedAtEpochMs ?: return@forEachIndexed
            val started = session.startedAtEpochMs ?: return@forEachIndexed
            if (started > ended || ended > nowEpochMs || ended <= 0L) return@forEachIndexed
            val hours = (nowEpochMs - ended) / 3_600_000.0
            // Duration and distance are alternative workload proxies, not measured intensity.
            // Never infer effort/heart rate or turn paused elapsed time into active work.
            val minutes = session.activeDurationMs.coerceIn(0L, ended - started) / 60_000.0
            val distance = session.distanceMeters.takeIf { it.isFinite() && it > 0 } ?: 0.0
            val dose = maxOf(minutes / cardioModel.minutesPerDose, cardioModel.metersPerDose?.let { distance / it } ?: 0.0).coerceIn(0.0, 20.0)
            if (dose <= 0.0) return@forEachIndexed
            val regions = cardioModel.regions(body)
            if (hours > RecoveryReadinessPolicy.HISTORY_HOURS) {
                knownRegions += regions.keys
                return@forEachIndexed
            }
            val identity = "cardio:" + session.uid.ifBlank { "legacy:$index:$ended" }
            regions.forEach { (region, fraction) ->
                val deficit = (1.0 - exp(-dose * fraction / 3.5)) * exp(-ln(2.0) * hours / cardioModel.halfLifeHours)
                fatigue[region] = 1.0 - (1.0 - (fatigue[region] ?: 0.0)) * (1.0 - deficit)
                evidence.getOrPut(region) { mutableListOf() }.add(RegionWorkloadEvidence(identity, Instant.ofEpochMilli(ended).toString(),
                    cardioModel.label, 0, fraction, cardioMinutes = minutes))
            }
        }
        val base = knownRegions.associateWith { 1.0 } + fatigue.mapValues { (_, deficit) -> (1.0 - deficit).coerceIn(0.05, 1.0) }
        val validPain = painFlags.intersect(if (body) BODY_RECOVERY_GROUPS.keys else RECOVERY_REGIONS.toSet())
        val readiness = base + validPain.associateWith { 0.0 }
        val computedScore = score(readiness, manualInput, nowEpochMs)
        val scored = if (evidence.isEmpty() && knownRegions.isNotEmpty()) computedScore.copy(
            explanation = "No mapped workload in the last 14 days. Previously trained regions use a recovered workload baseline; this is not a measurement of your present recovery."
        ) else computedScore
        val finalScore = if (validPain.isEmpty()) scored else scored.copy(
            state = "pain flagged", explanation = "Pain flagged in ${validPain.sorted().joinToString()}. Avoid painful movements; this estimate is not medical clearance.",
        )
        return RecoverySnapshot(readiness, evidence.mapValues { it.value.toList() }, validPain, finalScore)
    }

    private fun resolveRegionContribution(exercise: com.ironlog.app.ui.model.HistoryExercise): Map<String, Double> {
        val fine = resolveContribution(exercise)
        if (fine.isNotEmpty()) return foldContributions(fine, FINE_MUSCLE_TO_REGION)
        val key = when ((exercise.primaryMuscle ?: exercise.primaryMuscles.firstOrNull().orEmpty()).lowercase()) {
            "chest" -> "Push"
            "back", "lats" -> "Pull"
            "quads", "hamstrings", "glutes", "calves", "legs", "leg" -> "Legs"
            "biceps", "triceps", "arms", "forearms" -> "Arms"
            "shoulders", "delts" -> "Shoulders"
            "core", "abs", "abdominals", "obliques" -> "Core"
            else -> return emptyMap()
        }
        return mapOf(key to 1.0)
    }

    private fun isFailure(set: com.ironlog.app.ui.model.HistoryExerciseSet): Boolean =
        set.toFailure || set.type.equals("failure", true) || set.rir == 0.0 || set.rpe == 10.0

    private fun setRecoveryFactor(
        exercise: com.ironlog.app.ui.model.HistoryExercise,
        set: com.ironlog.app.ui.model.HistoryExerciseSet,
    ): Double {
        // Failure type/flag and RIR 0/RPE 10 describe the same effort evidence.
        val inferredRir = if (isFailure(set)) 0.0 else set.rir ?: set.rpe?.let { 10.0 - it }
        val effort = when {
            inferredRir == null -> 0.90
            inferredRir <= 0.0 -> 1.28
            inferredRir <= 1.0 -> 1.16
            inferredRir <= 2.0 -> 1.05
            inferredRir <= 3.0 -> 0.95
            else -> 0.80
        }
        val type = when (set.type.lowercase()) {
            "drop", "dropset" -> 1.14
            "amrap" -> 1.10
            else -> 1.0
        }
        val mode = TrainingSetPolicy.tracking(exercise)
        val repetitionBased = mode in setOf(TrackingMode.LOAD_REPS, TrackingMode.BODYWEIGHT_REPS,
            TrackingMode.ADDED_LOAD_REPS, TrackingMode.ASSISTED_REPS) ||
            (mode == TrackingMode.UNKNOWN && exercise.trackingType.isNullOrBlank() && !TrainingSetPolicy.isCardio(exercise))
        val longSet = if (repetitionBased && set.reps >= 12.0) 1.05 else 1.0
        return (effort * type * longSet).coerceIn(0.65, 1.55)
    }

    private fun exerciseRecoveryFactor(exercise: com.ironlog.app.ui.model.HistoryExercise): Double {
        val text = "${exercise.name} ${exercise.category.orEmpty()} ${exercise.equipment.orEmpty()}".lowercase()
        val lowerCompound = listOf("squat", "deadlift", "leg press", "lunge", "split squat", "hinge").any(text::contains)
        val lengthenedOrEccentric = listOf("romanian", "stiff leg", "good morning", "nordic", "fly", "pullover").any(text::contains)
        val isolation = listOf("curl", "extension", "raise", "pushdown", "calf").any(text::contains)
        return when {
            lowerCompound && lengthenedOrEccentric -> 1.22
            lowerCompound -> 1.14
            lengthenedOrEccentric -> 1.10
            isolation -> 0.90
            else -> 1.0
        }
    }

    private fun cleanMultipliers(raw: Map<String, Double>): Map<String, Double> = raw
        .filterValues { it.isFinite() }
        .mapValues { it.value.coerceIn(ReadinessCalibrationEngine.MIN, ReadinessCalibrationEngine.MAX) }

    private fun scoreFromManualInput(input: ManualRecoveryInput?, nowEpochMs: Long): Int? {
        if (input == null) return null
        if (input.soreness == 0 && input.sleepQuality == 0 && input.energy == 0) return null
        // Ensure manual input isn't too stale (e.g., > 48 hours)
        if (input.recordedAt <= 0L || input.recordedAt > nowEpochMs + 5 * 60_000L ||
            nowEpochMs - input.recordedAt > 48 * 3600_000L) return null
        
        // Value to weight. Sleep counts half: a few short nights mainly dent compound-lift
        // force, and single-joint strength is largely unaffected, so it nudges rather than leads.
        val signals = buildList {
            if (input.soreness in 1..5) add((1.0 - (input.soreness - 1) / 4.0) to 1.0)
            if (input.sleepQuality in 1..5) add(((input.sleepQuality - 1) / 4.0) to 0.5)
            if (input.energy in 1..5) add(((input.energy - 1) / 4.0) to 1.0)
        }
        if (signals.isEmpty()) return null
        val weighted = signals.sumOf { it.first * it.second } / signals.sumOf { it.second }
        val sleepOnly = signals.size == 1 && input.sleepQuality in 1..5
        val centeredWellness = (weighted - 0.5) * if (sleepOnly) 0.5 else 1.0
        return (centeredWellness * 30.0).roundToInt().coerceIn(-15, 15)
    }

    fun score(
        readiness: Map<String, Double>,
        manualInput: ManualRecoveryInput? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): RecoveryScore {
        val rows = readiness.filterValues { it.isFinite() }.mapValues { it.value.coerceIn(0.0, 1.0) }.entries.sortedBy { it.value }
        if (rows.isEmpty()) return RecoveryScore(0, "unknown", "Log a workout with known muscle targets to begin estimating recovery. Your check-in does not replace recorded workload.", hasEvidence = false)
        val limitingRegion = rows.firstOrNull()?.key
        val limiting = rows.firstOrNull()?.value
        val lowestThreeAverage = rows.take(3).map { it.value }.average().takeIf { it.isFinite() }
        // Readiness is a go/no-go aid for the muscles the next workout may need. A simple
        // whole-body mean hid a fatigued Push region behind five untouched regions.
        val baseScore = if (limiting == null || lowestThreeAverage == null) 70 else {
            ((0.75 * limiting + 0.25 * lowestThreeAverage) * 100.0).coerceIn(1.0, 99.0).roundToInt()
        }
        
        val manualOffset = scoreFromManualInput(manualInput, nowEpochMs)
        val s = (baseScore + (manualOffset ?: 0)).coerceIn(1, 99)
        
        val state = RecoveryReadinessPolicy.state(s)
        val explanation = if (manualOffset == null) {
            limitingRegion?.let { "Estimate led by $it workload, effort and time since training." }
                ?: "Not enough recent training data for a high-confidence estimate."
        } else {
            "Estimate blends the limiting muscle with your soreness, sleep and energy check-in."
        }
        return RecoveryScore(s, state, explanation, limitingRegion)
    }

    fun suggestions(readiness: Map<String, Double>): List<String> {
        val rows = readiness.filterValues { it.isFinite() }.mapValues { it.value.coerceIn(0.0, 1.0) }.entries.sortedByDescending { it.value }
        if (rows.isEmpty()) return emptyList()
        val top = rows.first()
        val low = rows.last()
        if (rows.size == 1) return listOf(
            "${top.key} estimated readiness: ${(top.value * 100).roundToInt()}%. Other regions have no mapped workload evidence." +
                if (top.value < 0.85) " Consider lighter work and reduce volume for this region." else ""
        )
        val out = mutableListOf("Among mapped regions, ${top.key} is most recovered (${(top.value * 100).roundToInt()}%).")
        if (top.key != low.key && low.value < 0.85) {
            out += "${low.key} is least recovered (${(low.value * 100).roundToInt()}%), reduce volume."
        }
        return out
    }

}
