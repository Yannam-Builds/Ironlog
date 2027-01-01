package com.ironlog.app.data.repository

import com.ironlog.app.data.model.*
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.plan.PlanJsonCodec
import com.ironlog.app.ui.viewmodel.RepositoryPlanUiSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlanRepRangeRoundTripTest {
    @get:Rule val temporary=TemporaryFolder()
    private fun plan(reps: String)=FullPlanObject(name="Range plan",goal="Hypertrophy",days=listOf(
        FullPlanDay(name="Day",exercises=listOf(PlanExerciseInput(exerciseId="bench",name="Bench",sets=3,reps=reps,
            definition=PlanExerciseDefinition(isCustom=true,trackingType="weight_reps",equipment="barbell"))))))

    @Test fun `ascii unicode and fixed targets survive plan persistence JSON and full backup restore`()=runBlocking {
        for (target in listOf("8-12","8–12","8")) {
            MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
                val repository=PlanRepository(store)
                repository.importPlansAtomically(listOf(plan(target)))
                val source=RepositoryPlanUiSource(repository,ExerciseRepository(boxStore=store))
                val ui=source.snapshot().single()
                assertEquals(target,ui.days.single().exercises.single().reps)
                assertEquals(target,PlanJsonCodec.decode(PlanJsonCodec.encode(ui).toString()).single().days.single().exercises.single().reps)
                val backups=ImportExportRepository(store,temporary.newFolder(),appearanceBackupStore=null)
                val payload=backups.exportDatabase()
                store.runInTx {
                    store.boxFor(PlanExerciseEntity::class.java).removeAll()
                    store.boxFor(PlanDayEntity::class.java).removeAll()
                    store.boxFor(PlanEntity::class.java).removeAll()
                }
                backups.runConfirmedImport(payload.toString(),"merge")
                assertEquals(target,source.snapshot().single().days.single().exercises.single().reps)
            }
        }
    }
    @Test fun `sync from performed workout preserves prescribed range instead of averaging actual reps`()=runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val repo=PlanRepository(store)
            repo.importPlansAtomically(listOf(plan("8-12")))
            val day=store.boxFor(PlanDayEntity::class.java).all.single().uid
            repo.syncPlanDayFromWorkout(day,listOf(WorkoutPerformedExercise(exerciseId="bench",prescribedReps="8–12",
                sets=listOf(WorkoutPerformedSet(reps=12.0),WorkoutPerformedSet(reps=11.0),WorkoutPerformedSet(reps=9.0)))))
            assertEquals("8-12",repo.getPlanExercisesSnapshot(day).single().reps)
            assertEquals(3,repo.getPlanExercisesSnapshot(day).single().sets)
            repo.syncPlanDayFromWorkout(day,listOf(WorkoutPerformedExercise(exerciseId="bench",prescribedReps="6-10")))
            assertEquals("6-10",repo.getPlanExercisesSnapshot(day).single().reps)
        }
    }
    @Test fun `save workout-added exercise persists its session range and set target`()=runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val repo=PlanRepository(store)
            repo.importPlansAtomically(listOf(plan("5")))
            val day=store.boxFor(PlanDayEntity::class.java).all.single().uid
            val session=com.ironlog.app.ui.state.WorkoutState(
                addedExercises=listOf(com.ironlog.app.ui.state.AddedExerciseEntry("bench","Bench")),
                targetOverrides=mapOf(1 to com.ironlog.app.ui.state.TargetOverride(4,8,com.ironlog.app.domain.training.RepTarget(8,12))),
                setLog=mapOf(1 to listOf(com.ironlog.app.ui.state.LoggedSet(reps=9.0))),
            )
            com.ironlog.app.ui.screens.workout.buildAddedExercisePlanInputs(session,1).forEach {
                repo.addExerciseToPlanDay(day,it)
            }
            val ui=RepositoryPlanUiSource(repo,ExerciseRepository(boxStore=store)).snapshot().single()
            val added=ui.days.single().exercises.last()
            assertEquals(4,added.sets)
            assertEquals("8-12",added.reps)
            val exported=PlanJsonCodec.decode(PlanJsonCodec.encode(ui).toString()).single().days.single().exercises.last()
            assertEquals("8-12",exported.reps)
            assertEquals(4,exported.sets)
            assertEquals(9.0,session.setLog[1]!!.single().reps,0.0)
        }
    }

}
