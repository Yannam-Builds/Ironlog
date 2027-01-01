package com.ironlog.app.navigation

import com.ironlog.app.data.model.FullPlanObject
import com.ironlog.app.data.objectbox.AppSettingEntity
import com.ironlog.app.data.objectbox.AthleteCalibrationEntity
import com.ironlog.app.data.objectbox.AthleteCalibrationEntity_
import com.ironlog.app.data.repository.PlanRepository
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.persistOnboardingBaselineAtomically
import com.ironlog.app.ui.screens.onboarding.OnboardingDraft
import io.objectbox.BoxStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Key storage precedes all DB work; the completion marker and starter plan commit together.
 * Repeated calls, including after process recreation, never import the starter plan twice.
 */
internal suspend fun persistOnboardingSetup(
    store: BoxStore,
    draft: OnboardingDraft,
    starterPlan: FullPlanObject?,
    saveKey: suspend () -> Unit,
    afterPlanImported: () -> Unit = {},
    nowEpochMs: Long = System.currentTimeMillis(),
): Boolean {
    require(nowEpochMs > 0L)
    if (draft.cloudAiApiKey.isNotBlank()) saveKey()
    return withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        store.callInTx {
            val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
            if (settings.getStringBlocking("onboarding_complete") == "true") return@callInTx false
            if (starterPlan != null) {
                val imported = PlanRepository(store).importPlansBlocking(listOf(starterPlan))
                check(imported.unresolvedExercises.isEmpty() && imported.skipped == 0) {
                    "Starter plan could not be imported completely."
                }
            }
            val merged = mergeOnboardingSettingsJson(settings.getStringBlocking("ironlog_settings") ?: "{}", draft)
            settings.setStringBlocking("ironlog_settings", merged.toString(), "json")
            onboardingBaselineSettingsFromDraft(draft).forEach { (key, value) ->
                if (key != "baseline_bodyweight_kg") settings.setStringBlocking(key, value,
                    if (value == "true" || value == "false") "boolean" else "string")
            }
            val calibration = store.boxFor(AthleteCalibrationEntity::class.java)
                .query(AthleteCalibrationEntity_.offlineUserId.equal("local")).build().use { it.findFirst() }
            persistOnboardingBaselineAtomically(store,
                buildCalibrationEntityFromOnboardingDraft(draft, calibration, nowEpochMs),
                draft.bodyweightKg.takeIf { it > 0 }?.toDouble(), nowEpochMs)
            // Fault injection at the final boundary exercises rollback of the imported plan,
            // settings, calibration, bodyweight and ledger writes together.
            if (starterPlan != null) afterPlanImported()
            settings.setStringBlocking("onboarding_state_migrated_v1", "true", "boolean")
            settings.setStringBlocking("onboarding_complete", "true", "boolean")
            true
        }
    }
}
