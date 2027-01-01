package com.ironlog.app.ui.screens.history

import com.ironlog.app.ui.model.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class CompletedWorkoutEditDraftTest {
    private val original = HistoryEntry("workout", "2026-01-01T12:34:56.789Z", duration = 61, rating = 3.5, imported = true,
        planDayUid = "day", exercises = listOf(HistoryExercise("row", "exercise", "Recorded name", trackingType = "weight_duration",
            sets = listOf(HistoryExerciseSet("set", weight = 20.123456789, reps = 61.25, rir = 1.5, rpe = 8.5,
                restSeconds = 77, completedAt = 1234L, note = "Recorded", isDropset = true)))))
    private val now = Instant.parse("2026-10-26T12:00:00Z")

    @Test fun untouchedAndNotesOnlyDraftPreserveExactHistoryAndSerialization() {
        val draft = CompletedWorkoutEditDraft(original)
        assertEquals(original, Json.decodeFromString<CompletedWorkoutEditDraft>(Json.encodeToString(draft)).validated(original, "lbs", now, ZoneOffset.UTC))
        val result = draft.copy(entry = original.copy(summaryText = "New notes")).validated(original, "lbs", now, ZoneOffset.UTC)
        assertEquals(original.copy(summaryText = "New notes"), result)
    }
    @Test fun explicitEditsConvertOnlyLoadAndKeepFractionalRirAndPerformedTimestamp() {
        val result = CompletedWorkoutEditDraft(original, mapOf("set:weight" to "100", "set:reps" to "62.5", "set:rir" to "2.5"))
            .validated(original, "lbs", now, ZoneOffset.UTC)
        val set = result.exercises.single().sets.single()
        assertEquals(45.359237, set.weight, 0.00001); assertEquals(62.5, set.reps, 0.0); assertEquals(2.5, set.rir!!, 0.0)
        assertEquals(1234L, set.completedAt); assertEquals(77, set.restSeconds); assertEquals(61, result.duration)
    }
    @Test fun invalidSparseDraftCannotBeSavedAndDoesNotMutateOriginal() {
        val draft = CompletedWorkoutEditDraft(original, mapOf("set:rir" to "oops"))
        assertTrue(runCatching { draft.validated(original, "kg", now, ZoneOffset.UTC) }.isFailure)
        assertEquals(1.5, original.exercises.single().sets.single().rir!!, 0.0)
    }
}
