package com.ironlog.app.ui.screens

import com.ironlog.app.ui.screens.workout.previousSetInput
import com.ironlog.app.ui.state.*
import org.junit.Assert.*
import org.junit.Test

class PreviousSetInputTest {
    @Test fun nextSetUsesItsOwnPreviousValuesWithoutOverwritingManualChanges() {
        val last = LoggedSet(weight = 100.0, reps = 8.0)
        assertEquals(WorkoutInput("105", "7"), previousSetInput(WorkoutInput("100", "8"), last, GhostSet(105.0, 7.0), "weight_reps", "kg"))
        assertEquals(WorkoutInput("110", "6"), previousSetInput(WorkoutInput("110", "6"), last, GhostSet(105.0, 7.0), "weight_reps", "kg"))
    }
    @Test fun poundsInputStillAdvancesAfterCanonicalGramRounding() {
        val next = previousSetInput(WorkoutInput("100", "8"), LoggedSet(weight = 45.359, reps = 8.0), GhostSet(50.0, 7.0), "weight_reps", "lbs")
        assertEquals(110.23, next.weight.toDouble(), 0.01)
        assertEquals("7", next.reps)
    }
    @Test fun blankFieldsPrefillDisplayUnitsAndDistanceStaysKm() {
        val pounds = previousSetInput(WorkoutInput(), null, GhostSet(100.0, 8.0), "weight_reps", "lbs")
        assertEquals(220.46, pounds.weight.toDouble(), 0.01)
        assertEquals("8", pounds.reps)
        assertEquals("2.5", previousSetInput(WorkoutInput(), null, GhostSet(2.5, 600.0), "duration_distance", "lbs").weight)
    }
}
