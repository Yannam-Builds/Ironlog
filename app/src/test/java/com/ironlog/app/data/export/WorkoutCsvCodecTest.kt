package com.ironlog.app.data.export

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.model.HistoryExerciseSet
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class WorkoutCsvCodecTest {
    @Test fun semanticDateNameAndDistanceAliasesCannotSilentlySelectConflictingColumns() {
        val conflictingCsvs = listOf(
            "date,start_time,exercise_name,weight_kg,reps\n2026-10-12,2026-10-13,Bench,100,8",
            "date,exercise_name,exercise_title,weight_kg,reps\n2026-10-12,Bench,Squat,100,8",
            "date,exercise_name,distance_km,distance_miles,seconds\n2026-10-12,Treadmill,5,5,1800",
        )
        for (csv in conflictingCsvs) {
            assertThrows(IllegalArgumentException::class.java) { WorkoutCsvCodec.parse(csv) }
        }
    }

    @Test fun exerciseUidRemainsIdentityWithExplicitNameAndFallbackLabelWithoutName() {
        val explicit = WorkoutCsvCodec.parse("date,exercise_name,exercise_uid,weight_kg,reps\n" +
            "2026-10-12,Paused Bench,bench-id,100,8").rows.single()
        assertEquals("Paused Bench", explicit.exerciseName)
        assertEquals("bench-id", explicit.exerciseId)
        val fallback = WorkoutCsvCodec.parse("date,exercise_uid,weight_kg,reps\n" +
            "2026-10-12,bench-id,100,8").rows.single()
        assertEquals("bench-id", fallback.exerciseName)
        assertEquals("bench-id", fallback.exerciseId)
    }

    @Test fun startEndAndWorkoutDurationRemainDistinctFromSetSeconds() {
        val row = WorkoutCsvCodec.parse("start_time,end_time,exercise_title,workout_duration_seconds,duration_seconds,distance_km\n" +
            "2026-10-12T10:00:00Z,2026-10-12T11:00:00Z,Treadmill,3600,1800,5").rows.single()
        assertEquals(3600, row.durationSeconds)
        assertEquals(1800.0, row.reps, 0.0)
        assertEquals(5.0, row.weight, 0.0)
    }

    @Test fun zeroPlaceholdersDoNotTurnRepetitionsIntoDuration() {
        val csv = "date,exercise_name,weight_kg,reps,seconds,distance_km\n" +
            "2026-10-12,Bench Press,100,8,0,0\n" +
            "2026-10-12,Treadmill,0,0,1800,5\n" +
            "2026-10-12,Weighted Hold,20,0,60,0"
        val rows = WorkoutCsvCodec.parse(csv).rows
        assertEquals(8.0, rows[0].reps, 0.0)
        assertEquals(100.0, rows[0].weight, 0.0)
        assertEquals("weight_reps", rows[0].trackingType)
        assertEquals("duration_distance", rows[1].trackingType)
        assertEquals(5.0, rows[1].weight, 0.0)
        assertEquals(1800.0, rows[1].reps, 0.0)
        assertEquals("duration_weight", rows[2].trackingType)
        assertEquals(20.0, rows[2].weight, 0.0)
        assertEquals(60.0, rows[2].reps, 0.0)
    }

    @Test fun explicitTrackingTypeTakesPriorityOverUnusedMeasurementColumns() {
        val row = WorkoutCsvCodec.parse("date,exercise_name,weight_kg,reps,seconds,distance_km,tracking_type\n" +
            "2026-10-12,Bench Press,100,8,60,5,weight_reps").rows.single()
        assertEquals("weight_reps", row.trackingType)
        assertEquals(100.0, row.weight, 0.0)
        assertEquals(8.0, row.reps, 0.0)
    }

    @Test fun invalidInferenceMeasurementsAreRejectedRatherThanIgnored() {
        for (value in listOf("broken", "NaN", "Infinity", "-1")) {
            assertThrows(IllegalArgumentException::class.java) {
                WorkoutCsvCodec.parse("date,exercise_name,weight_kg,reps,seconds,distance_km\n" +
                    "2026-10-12,Bench Press,100,8,$value,0")
            }
            assertThrows(IllegalArgumentException::class.java) {
                WorkoutCsvCodec.parse("date,exercise_name,weight_kg,reps,seconds,distance_km\n" +
                    "2026-10-12,Treadmill,0,0,60,$value")
            }
        }
    }

    @Test fun canonicalKgSelfRoundTripDoesNotRoundFractionalLoads() {
        val history = listOf(HistoryEntry("workout", "2026-10-12T10:00:00Z", exercises = listOf(
            HistoryExercise("row", "bench", "Bench", listOf(HistoryExerciseSet(weight = 1.23456, reps = 8.0)), trackingType = "weight_reps"),
        )))
        assertEquals(1.23456, WorkoutCsvCodec.parse(WorkoutCsvCodec.encode(history), "lbs").rows.single().weight, 0.0)
    }

    @Test fun semanticWeightHeaderCollisionsFailInsteadOfSelectingABlankOrConflictingLoad() {
        for (values in listOf(",225", "100,225")) {
            assertThrows(IllegalArgumentException::class.java) {
                WorkoutCsvCodec.parse("date,exercise_name,weight_kg,weight_lbs,reps\n2026-10-12,Bench,$values,8")
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            WorkoutCsvCodec.parse("date,exercise_name,weight,weight_kg,reps\n2026-10-12,Bench,100,100,8")
        }
    }

    @Test fun poundsAreConvertedOnceUsingTheHeaderNotColumnOrder() {
        val row = WorkoutCsvCodec.parse("Reps,Exercise Name,Date,Weight (lbs),Workout Name\n8,Bench,2026-10-12T10:00:00Z,225,Push").rows.single()
        assertEquals(102.058, row.weight, .00001)
        assertEquals(8.0, row.reps, 0.0)
        assertEquals(Instant.parse("2026-10-12T10:00:00Z").toEpochMilli(), row.startedAt)
    }

    @Test fun fallbackUnitsApplyOnlyToHeadersWithoutUnits() {
        val header = "date,workout_name,exercise_name,weight,reps\n2026-10-12,Push,Bench,225,8"
        assertEquals(102.058, WorkoutCsvCodec.parse(header, "lbs").rows.single().weight, .00001)
        assertEquals(225.0, WorkoutCsvCodec.parse(header.replace(",weight,", ",weight_kg,"), "lbs").rows.single().weight, 0.0)
    }

    @Test fun quotedMultilineNotesAndEscapedNamesSurvive() {
        val csv = "date,workout_name,exercise_name,weight_kg,reps,notes\r\n2026-10-12,Push,\"Bench, \"\"paused\"\"\",100,8,\"First line\nsecond line\""
        val row = WorkoutCsvCodec.parse(csv).rows.single()
        assertEquals("Bench, \"paused\"", row.exerciseName)
        assertEquals("First line\nsecond line", row.note)
    }

    @Test fun hevyKeepsSessionTimesRatherThanGroupingEveryWorkoutOnADay() {
        val csv = "title,start_time,end_time,exercise_title,set_index,set_type,weight_lbs,reps\nPush,12 Oct 2026 10:00,12 Oct 2026 11:00,Bench,0,warmup,45,10\nPull,12 Oct 2026 17:00,12 Oct 2026 17:30,Row,0,normal,100,8"
        val rows = WorkoutCsvCodec.parse(csv).rows
        assertEquals(2, rows.map { it.sessionKey }.distinct().size)
        assertEquals(listOf(3600, 1800), rows.map { it.durationSeconds })
        assertEquals("warmup", rows.first().type)
    }

    @Test fun selfExportPreservesTimedDistanceAndEffortWithoutPoundsConversion() {
        val history = listOf(HistoryEntry("workout", "2026-10-12T10:00:00Z", 3600, name = "Mixed", exercises = listOf(
            HistoryExercise("row", "run", "Treadmill", listOf(HistoryExerciseSet(weight = 5.0, reps = 1800.0, note = "Easy")), trackingType = "duration_distance"),
            HistoryExercise("row2", "bench", "Bench", listOf(HistoryExerciseSet(weight = 100.0, reps = 8.0, type = "drop", rpe = 8.5, rir = 1.5)), trackingType = "weight_reps"),
        )))
        val rows = WorkoutCsvCodec.parse(WorkoutCsvCodec.encode(history), "lbs").rows
        assertEquals(5.0, rows.first().weight, 0.0)
        assertEquals(1800.0, rows.first().reps, 0.0)
        assertEquals(100.0, rows.last().weight, 0.0)
        assertEquals(8.5, rows.last().rpe!!, 0.0)
        assertEquals(1.5, rows.last().rir!!, 0.0)
        assertEquals("drop", rows.last().type)
        assertEquals(3600, rows.last().durationSeconds)
    }

    @Test fun malformedValuesAreRejectedInsteadOfPartiallyImported() {
        for (value in listOf("NaN", "Infinity", "-1", "broken")) {
            assertThrows(IllegalArgumentException::class.java) {
                WorkoutCsvCodec.parse("date,workout_name,exercise_name,weight_kg,reps\n2026-10-12,Push,Bench,$value,8")
            }
        }
    }

    @Test fun missingDurationIsUnknownZeroRatherThanInventedThirtyMinutes() {
        assertEquals(0, WorkoutCsvCodec.parse("date,workout_name,exercise_name,weight_kg,reps\n2026-10-12,Push,Bench,100,8").rows.single().durationSeconds)
    }

    @Test fun ambiguousHeadersAndUnclosedQuotesFailBeforeAnyWrite() {
        assertThrows(IllegalArgumentException::class.java) {
            WorkoutCsvCodec.parse("date,workout_name,exercise_name,weight_kg,weight_kg,reps\n2026-10-12,Push,Bench,100,200,8")
        }
        assertThrows(IllegalArgumentException::class.java) {
            WorkoutCsvCodec.parse("date,workout_name,exercise_name,weight_kg,reps\n2026-10-12,Push,\"Bench,100,8")
        }
    }
}
