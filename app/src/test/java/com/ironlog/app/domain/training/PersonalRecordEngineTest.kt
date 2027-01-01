package com.ironlog.app.domain.training

import com.ironlog.app.ui.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class PersonalRecordEngineTest {
    private val now = Instant.parse("2026-10-15T12:00:00Z")
    private fun exercise(weight: Double, reps: Double = 8.0, mode: String = "weight_reps", equipment: String = "barbell") =
        HistoryExercise(id = "row", exerciseId = "bench", name = "Bench press", trackingType = mode, equipment = equipment,
            sets = listOf(HistoryExerciseSet(id = "set", weight = weight, reps = reps)))
    private fun workout(id: String, day: Int, exercise: HistoryExercise) = HistoryEntry(id, "2026-10-${day.toString().padStart(2, '0')}T10:00:00Z", exercises = listOf(exercise))

    @Test fun `first records are baselines ties do not beat and retained history recomputes after delete edit and reset`() {
        val first = workout("a", 10, exercise(60.0))
        val tied = workout("b", 11, exercise(60.0))
        val improved = workout("c", 12, exercise(65.0))
        assertTrue(PersonalRecordEngine.project(listOf(first), now = now).all { it.previousValue == null })
        val all = PersonalRecordEngine.project(listOf(improved, first, tied), now = now)
        assertFalse(all.any { it.workoutId == "b" })
        assertTrue(all.any { it.workoutId == "c" && it.key.kind == PersonalRecordKind.HEAVIEST_LOAD && it.isImprovement })
        assertFalse(PersonalRecordEngine.project(listOf(first, tied), now = now).any { it.isImprovement })
        assertFalse(PersonalRecordEngine.project(listOf(first, improved.copy(exercises = listOf(exercise(55.0)))), now = now)
            .any { it.key.kind == PersonalRecordKind.HEAVIEST_LOAD && it.isImprovement })
        assertTrue(PersonalRecordEngine.project(listOf(first, improved), resetAt = Instant.parse("2026-10-11T12:00:00Z"), now = now)
            .all { !it.isImprovement && it.workoutId == "c" })
        assertEquals(all, PersonalRecordEngine.project(listOf(first, tied, improved), now = now))
    }

    @Test fun `repetitions compare only at matching canonical loads and equivalent pounds tie`() {
        val kg = 100.0 * 0.45359237
        val history = listOf(workout("a", 10, exercise(kg)), workout("b", 11, exercise(45.359237)),
            workout("c", 12, exercise(kg, 9.0)), workout("d", 13, exercise(30.0, 20.0)))
        val reps = PersonalRecordEngine.project(history, now = now).filter { it.key.kind == PersonalRecordKind.MOST_REPS }
        assertFalse(reps.any { it.workoutId == "b" })
        assertTrue(reps.single { it.workoutId == "c" }.isImprovement)
        assertFalse(reps.single { it.workoutId == "d" }.isImprovement)
    }

    @Test fun `unknown tracking warmups invalid sets future work and incompatible equipment cannot beat records`() {
        val base = exercise(60.0)
        val cases = listOf(base.copy(sets = listOf(base.sets.single().copy(weight = 100.0, isWarmup = true))),
            exercise(Double.NaN), exercise(100.0, mode = "unknown"), exercise(100.0, equipment = "dumbbell"))
        val events = PersonalRecordEngine.project(listOf(workout("a", 10, base)) + cases.mapIndexed { i, ex -> workout("x$i", 11, ex) } +
            workout("future", 20, exercise(150.0)), now = now)
        assertFalse(events.any { it.isImprovement })
        assertFalse(events.any { it.workoutId in setOf("x0", "x1", "x2", "future") })
    }

    @Test fun `assisted records favor less assistance at same reps and never estimate external load one RM`() {
        fun assisted(load: Double, reps: Double = 8.0) = exercise(load, reps, "assisted_bodyweight", "machine").copy(name = "Assisted pull-up", isBodyweight = true)
        val events = PersonalRecordEngine.project(listOf(workout("a", 10, assisted(30.0)), workout("b", 11, assisted(25.0)),
            workout("c", 12, assisted(35.0)), workout("d", 13, assisted(20.0, 2.0))), now = now)
        assertTrue(events.single { it.workoutId == "b" && it.key.kind == PersonalRecordKind.LEAST_ASSISTANCE }.isImprovement)
        assertFalse(events.any { it.workoutId == "c" && it.isImprovement })
        assertFalse(events.any { it.workoutId == "d" && it.key.kind == PersonalRecordKind.LEAST_ASSISTANCE && it.isImprovement })
        assertFalse(events.any { it.key.kind in setOf(PersonalRecordKind.ESTIMATED_ONE_RM, PersonalRecordKind.HEAVIEST_LOAD) })
    }

    @Test fun `duration and distance retain their own units and weighted holds compare at same load`() {
        val timed = listOf(workout("a", 10, exercise(0.0, 30.0, "duration", "bodyweight")),
            workout("b", 11, exercise(0.0, 45.0, "duration", "bodyweight")))
        assertTrue(PersonalRecordEngine.project(timed, now = now).single { it.workoutId == "b" }.isImprovement)
        val distance = PersonalRecordEngine.project(listOf(workout("a", 10, exercise(1.0, 300.0, "duration_distance", "treadmill")),
            workout("b", 11, exercise(2.0, 450.0, "duration_distance", "treadmill"))), now = now)
        assertTrue(distance.any { it.key.kind == PersonalRecordKind.FARTHEST_DISTANCE && it.value == 2.0 && it.isImprovement })
        assertFalse(distance.any { it.key.kind == PersonalRecordKind.HEAVIEST_LOAD })
        val holds = PersonalRecordEngine.project(listOf(workout("a", 10, exercise(20.0, 30.0, "duration_weight")),
            workout("b", 11, exercise(10.0, 60.0, "duration_weight"))), now = now)
        assertFalse(holds.any { it.isImprovement })
    }
    @Test fun `stable exercise with unspecified setup establishes and improves its own records`() {
        val events = PersonalRecordEngine.project(listOf(workout("a", 10, exercise(60.0, equipment = "")),
            workout("b", 11, exercise(65.0, equipment = "  "))), now = now)
        assertTrue(events.any { it.workoutId == "b" && it.key.kind == PersonalRecordKind.HEAVIEST_LOAD && it.isImprovement })
        assertTrue(events.all { it.key.equipment == "unspecified" })
    }
    @Test fun `unspecified setup stays separate from known setup and another stable exercise`() {
        val history = listOf(workout("a", 10, exercise(60.0, equipment = "")),
            workout("b", 11, exercise(65.0, equipment = "barbell")),
            workout("c", 12, exercise(70.0, equipment = "").copy(exerciseId = "another-bench")))
        val events = PersonalRecordEngine.project(history, now = now)
        assertEquals(3, events.count { it.key.kind == PersonalRecordKind.HEAVIEST_LOAD })
        assertFalse(events.any { it.isImprovement })
    }
    @Test fun `missing stable identity and unknown equipment cannot merge by display name`() {
        val events = PersonalRecordEngine.project(listOf(workout("a", 10, exercise(60.0, equipment = "").copy(exerciseId = "")),
            workout("b", 11, exercise(65.0, equipment = "").copy(exerciseId = ""))), now = now)
        assertTrue(events.isEmpty())
        assertTrue(PersonalRecordEngine.project(listOf(workout("c", 12,
            exercise(70.0, equipment = "unspecified").copy(exerciseId = ""))), now = now).isEmpty())
    }

}
