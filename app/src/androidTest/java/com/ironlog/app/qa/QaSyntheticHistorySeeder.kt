package com.ironlog.app.qa

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.model.CompletedExerciseInput
import com.ironlog.app.data.model.CreateCompletedWorkoutInput
import com.ironlog.app.data.model.HistoricalWorkoutSaveResult
import com.ironlog.app.data.model.SetInput
import com.ironlog.app.data.repository.BodyMeasurementInput
import com.ironlog.app.data.repository.BodyMeasurementRepository
import com.ironlog.app.data.repository.WorkoutRepository
import com.ironlog.app.domain.intelligence.StrengthTracker
import com.ironlog.app.domain.intelligence.WeightDependentOneRm
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import kotlin.math.exp
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fills a QA build with a synthetic lifter whose true strength is known, through the app's own
 * "log a past workout" path. Never runs by default: it needs `-e ironlogSeedQa true` AND a
 * target package ending in ".searchqa", so it cannot touch a personal install.
 *
 * Designed truth (14 weeks, Mon/Wed/Fri, ending yesterday):
 *  - Barbell Squat 120 kg 1RM, +0.5% per week (progressing)
 *  - Barbell Bench Press 90 kg, +0.5%/week for 4 weeks, then flat (stalled)
 *  - Barbell Deadlift 150 kg, +0.4%/week for 6 weeks, then -1%/week (regressing)
 *  - Overhead Press 55 kg, +0.6%/week; rows logged without RIR (assumed-effort path)
 *  - Final session is chest-heavy (> 11 reference sets) to exercise the session-volume card.
 * Day-to-day form varies 3.5%; logged RIR is off by up to one rep. Bodyweight 82 kg.
 */
@RunWith(AndroidJUnit4::class)
class QaSyntheticHistorySeeder {
    private data class Lift(val id: String, val name: String, val start: Double, val weekly: (Int) -> Double,
                            val sets: Int, val reps: Int, val logEffort: Boolean = true)

    @Test fun seed() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("opt-in only", args.getString("ironlogSeedQa") == "true")
        assumeTrue("QA package only", target.packageName.endsWith(".searchqa"))

        val zone = ZoneId.systemDefault()
        val rng = Random(2026)
        val weeks = 14
        val today = LocalDate.now(zone)
        val start = today.minusWeeks(weeks.toLong()).with(java.time.DayOfWeek.MONDAY)
        val dayA = listOf(
            Lift("barbell_squat", "Barbell Squat", 120.0, { 0.005 }, 3, 5),
            Lift("barbell_bench_press", "Barbell Bench Press", 90.0, { w -> if (w < 4) 0.005 else 0.0 }, 3, 5),
            Lift("bent_over_barbell_row", "Bent Over Barbell Row", 85.0, { 0.004 }, 3, 8, logEffort = false),
            Lift("dumbbell_lateral_raise", "Dumbbell Lateral Raise", 22.0, { 0.004 }, 3, 12),
        )
        val dayB = listOf(
            Lift("barbell_deadlift", "Barbell Deadlift", 150.0, { w -> if (w < 6) 0.004 else -0.01 }, 3, 5),
            Lift("overhead_press", "Overhead Press", 55.0, { 0.006 }, 3, 6),
            Lift("lat_pulldown", "Lat Pulldown", 80.0, { 0.004 }, 3, 10),
            Lift("dumbbell_bicep_curl", "Dumbbell Bicep Curl", 20.0, { 0.004 }, 3, 10),
        )
        val workouts = WorkoutRepository()
        val truth = JSONObject()
        val oneRm = (dayA + dayB).associate { it.id to it.start }.toMutableMap()
        var saved = 0
        var day = start
        var session = 0
        val sessionDays = mutableListOf<LocalDate>()
        while (day.isBefore(today)) {
            if (day.dayOfWeek in setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.FRIDAY)) sessionDays += day
            day = day.plusDays(1)
        }
        var lastDay = start
        sessionDays.forEachIndexed { index, d ->
            val week = ((d.toEpochDay() - start.toEpochDay()) / 7).toInt()
            // Advance every lift's true 1RM by its designed weekly rate for the elapsed days.
            val elapsedWeeks = (d.toEpochDay() - lastDay.toEpochDay()) / 7.0
            (dayA + dayB).forEach { lift -> oneRm[lift.id] = oneRm.getValue(lift.id) * exp(lift.weekly(week) * elapsedWeeks) }
            lastDay = d
            val isFinal = index == sessionDays.lastIndex
            val lifts = if (isFinal) listOf(
                dayA[1].copy(sets = 6),
                Lift("incline_dumbbell_press", "Incline Dumbbell Press", 36.0, { 0.0 }, 6, 10),
            ) else if (index % 2 == 0) dayA else dayB
            val form = exp(rng.nextGaussian() * 0.035)
            val exercises = lifts.map { lift ->
                val today1Rm = (oneRm[lift.id] ?: lift.start) * form
                val step = if (lift.id.startsWith("dumbbell")) 1.0 else 2.5
                val load = StrengthTracker.suggestLoad(today1Rm, lift.reps, 2.0, step) ?: lift.start * 0.7
                val sets = (0 until lift.sets).map { s ->
                    // Reps actually achievable at this load, minus fatigue across sets.
                    var rtf = 1.0
                    while (rtf < 30 && (WeightDependentOneRm.estimate(load, rtf + 0.05) ?: Double.MAX_VALUE) <= today1Rm) rtf += 0.05
                    val reps = minOf(lift.reps, (rtf - 1.0 - s * 0.5).toInt().coerceAtLeast(1))
                    val trueRir = (rtf - s * 0.5 - reps).coerceAtLeast(0.0)
                    val loggedRir = (trueRir + rng.nextGaussian() * 0.8).let { Math.round(it).toDouble().coerceIn(0.0, 5.0) }
                    SetInput(weight = load, reps = reps.toDouble(), rir = if (lift.logEffort) loggedRir else null, type = "normal",
                        completedAt = d.atTime(18, 10 + s * 3).atZone(zone).toInstant().toEpochMilli())
                }
                CompletedExerciseInput(exerciseId = lift.id, name = lift.name, trackingType = "weight_reps", sets = sets)
            }
            val startedAt = d.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
            val result = workouts.saveHistoricalWorkout(CreateCompletedWorkoutInput(
                name = if (isFinal) "QA chest day" else if (index % 2 == 0) "QA Day A" else "QA Day B",
                startedAt = startedAt, durationSeconds = 3600, exerciseData = exercises, uid = "qa-synthetic-$index",
            ), zone, allowSameDay = true)
            if (result is HistoricalWorkoutSaveResult.Saved) saved++
            session++
        }
        BodyMeasurementRepository().addBodyMeasurement(BodyMeasurementInput(measuredAt = System.currentTimeMillis() - 3_600_000, bodyweight = 82.0))
        (dayA + dayB).forEach { truth.put(it.id, JSONObject().put("name", it.name).put("finalTrue1RmKg", oneRm.getValue(it.id))) }
        truth.put("sessionsSaved", saved).put("sessions", sessionDays.size)
            .put("design", JSONArray(listOf("squat progressing +0.5%/wk", "bench +0.5%/wk 4 wk then flat",
                "deadlift +0.4%/wk 6 wk then -1%/wk", "ohp +0.6%/wk", "rows logged without RIR", "final session chest-heavy")))
        File(target.getExternalFilesDir(null), "qa-synthetic-truth.json").writeText(truth.toString(1))
        check(saved == sessionDays.size) { "saved $saved of ${sessionDays.size}" }
    }
}
