package com.ironlog.app.widget

import com.ironlog.app.data.model.FullPlanDay
import com.ironlog.app.data.model.FullPlanObject
import com.ironlog.app.data.model.PlanExerciseDefinition
import com.ironlog.app.data.model.PlanExerciseInput
import com.ironlog.app.data.objectbox.CardioSessionEntity
import com.ironlog.app.data.objectbox.MyObjectBox
import com.ironlog.app.data.objectbox.useRegistered
import com.ironlog.app.data.repository.ExerciseRepository
import com.ironlog.app.data.repository.PlanRepository
import com.ironlog.app.domain.intelligence.ReadinessCalibrationEngine
import com.ironlog.app.domain.intelligence.RecoveryReadinessEngine
import com.ironlog.app.domain.intelligence.WorkoutSuggestionEngine
import com.ironlog.app.ui.screens.home.homePlanDaysByRecovery
import com.ironlog.app.ui.viewmodel.RepositoryPlanUiSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WidgetWorkoutRecommendationTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `widget and Home prefer Bench after a completed treadmill session`() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val plans = PlanRepository(store)
            plans.importPlansAtomically(listOf(FullPlanObject(
                name = "Two-day plan", goal = "General Fitness",
                days = listOf(day("Squat"), day("Bench")),
            )))
            val plan = RepositoryPlanUiSource(plans, ExerciseRepository(boxStore = store)).snapshot().single()
            val now = System.currentTimeMillis()
            val treadmill = CardioSessionEntity().apply {
                uid = "treadmill"
                sport = "TREADMILL"
                status = "PAUSED"
                startedAtEpochMs = now - 100 * 60_000L
                endedAtEpochMs = now - 10 * 60_000L
                activeDurationMs = 90 * 60_000L
            }
            val sessions = store.boxFor(CardioSessionEntity::class.java)
            sessions.put(treadmill)
            val widgets = WidgetDataRepository(store)
            assertEquals("Squat", widgets.buildWidgetState(emptyList(), 2).recommendedDayName)

            treadmill.status = "COMPLETED"
            sessions.put(treadmill)
            val widget = widgets.buildWidgetState(emptyList(), 2)
            val readiness = RecoveryReadinessEngine.snapshot(
                history = emptyList(), nowEpochMs = widget.lastUpdatedEpochMs,
                cardioSessions = listOf(treadmill),
                halfLifeMultipliers = ReadinessCalibrationEngine.halfLifeMultipliers(emptyList()),
            ).readiness
            val homeDay = requireNotNull(homePlanDaysByRecovery(plan.days, readiness, WorkoutSuggestionEngine())).first()
            assertEquals("Bench", homeDay.name)
            assertEquals(homeDay.name, widget.recommendedDayName)
        }
    }

    private fun day(name: String) = FullPlanDay(name = name, exercises = listOf(PlanExerciseInput(
        exerciseId = name.lowercase(), name = name, sets = 3, reps = "8",
        definition = PlanExerciseDefinition(isCustom = true, trackingType = "weight_reps", equipment = "barbell"),
    )))
}
