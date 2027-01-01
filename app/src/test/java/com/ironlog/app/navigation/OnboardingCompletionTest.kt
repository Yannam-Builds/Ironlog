package com.ironlog.app.navigation

import com.ironlog.app.data.model.*
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.ui.screens.onboarding.OnboardingDraft
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OnboardingCompletionTest {
    @get:Rule val temporary = TemporaryFolder()
    private val plan = FullPlanObject(name = "Starter", days = listOf(FullPlanDay(name = "A", exercises = listOf(
        PlanExerciseInput(name = "Custom Press", sets = 3, reps = "8", restSeconds = 90)))))

    @Test fun failureAfterPlanImportRollsBackEverythingAndRetryImportsOnePlan() = runTest {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            val draft = OnboardingDraft(userName = "Athlete", bodyweightKg = 70, trainingAgeMonths = 19)
            assertTrue(runCatching {
                persistOnboardingSetup(store, draft, plan, saveKey = {}, afterPlanImported = { error("injected") }, nowEpochMs = 1000L)
            }.isFailure)
            assertEquals(0L, store.boxFor(PlanEntity::class.java).count())
            assertEquals(0L, store.boxFor(PlanDayEntity::class.java).count())
            assertEquals(0L, store.boxFor(PlanExerciseEntity::class.java).count())
            assertEquals(0L, store.boxFor(ExerciseEntity::class.java).count())
            assertEquals(0L, store.boxFor(AppSettingEntity::class.java).count())
            assertEquals(0L, store.boxFor(AthleteCalibrationEntity::class.java).count())
            assertEquals(0L, store.boxFor(IronLedgerEventEntity::class.java).count())
            assertEquals(0L, store.boxFor(GamificationProfileEntity::class.java).count())
            assertEquals(0L, store.boxFor(BodyMeasurementEntity::class.java).count())
            assertTrue(persistOnboardingSetup(store, draft, plan, saveKey = {}, nowEpochMs = 2000L))
            assertFalse(persistOnboardingSetup(store, draft, plan, saveKey = {}, nowEpochMs = 3000L))
            assertEquals(1L, store.boxFor(PlanEntity::class.java).count())
            assertEquals(1L, store.boxFor(PlanExerciseEntity::class.java).count())
            assertEquals("true", SettingsRepository(store.boxFor(AppSettingEntity::class.java)).getString("onboarding_complete"))
            assertEquals(1L, store.boxFor(BodyMeasurementEntity::class.java).count())
        }
    }

    @Test fun cloudCredentialFailurePreventsAllDatabaseCompletionWrites() = runTest {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            assertTrue(runCatching {
                persistOnboardingSetup(store, OnboardingDraft(cloudAiApiKey = "test-key"), plan,
                    saveKey = { error("key store unavailable") }, nowEpochMs = 1000L)
            }.isFailure)
            assertEquals(0L, store.boxFor(PlanEntity::class.java).count())
            assertEquals(0L, store.boxFor(AppSettingEntity::class.java).count())
        }
    }

    @Test fun customEndpointAndModelSurviveCompletionAndNoTemplateLeavesPlansEmpty() = runTest {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            val draft = OnboardingDraft(cloudAiProviderPreset = "custom", cloudAiBaseUrl = "https://example.test/v1",
                cloudAiModelName = "custom-model")
            persistOnboardingSetup(store, draft, null, saveKey = {}, nowEpochMs = 1000L)
            val json = org.json.JSONObject(SettingsRepository(store.boxFor(AppSettingEntity::class.java)).getString("ironlog_settings"))
            assertEquals("https://example.test/v1", json.getString("cloudAiBaseUrl"))
            assertEquals("custom-model", json.getString("cloudAiModelName"))
            assertEquals(0L, store.boxFor(PlanEntity::class.java).count())
            assertEquals(0L, store.boxFor(BodyMeasurementEntity::class.java).count())
            assertEquals(0L, store.boxFor(GamificationProfileEntity::class.java).all.single().totalXp)
        }
    }
}
