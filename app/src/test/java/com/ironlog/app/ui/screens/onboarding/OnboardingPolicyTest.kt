package com.ironlog.app.ui.screens.onboarding

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class OnboardingPolicyTest {
    @Test fun weightUnitsFormatCanonicalSlotsWithoutRewritingClaims() {
        val vm = OnboardingViewModel()
        assertEquals("Not provided", onboardingWeightLabel(0, "kg"))
        assertEquals(70, onboardingWeightPickerInitial(0, 70))
        assertEquals(6, onboardingWeightPickerInitial(0, 6))
        assertEquals(0, vm.draft.value.bodyweightKg)
        vm.updateBodyweightKg(70)
        assertEquals("70 kg", onboardingWeightLabel(70, "kg"))
        assertEquals("154 lb", onboardingWeightLabel(70, "lbs"))
        repeat(10) { vm.updateWeightUnit("lbs"); vm.updateWeightUnit("kg") }
        assertEquals(70, vm.draft.value.bodyweightKg)
        assertEquals("1.61 km run (1 mile)", onboardingRunBenchmarkLabel("kg"))
        assertEquals("1-mile run", onboardingRunBenchmarkLabel("lbs"))
        assertEquals(1609.344, ONBOARDING_RUN_BENCHMARK_METERS, 0.0)
    }

    @Test fun progressionLabelsUseCanonicalIntentWhileRetainingLegacyIds() {
        assertEquals(listOf("Conservative", "Balanced", "Aggressive"), OnboardingConfig.baselineOptions.map { it.label })
        assertEquals(listOf("LINEAR", "DOUBLE_PROGRESSION", "UNDULATING"), OnboardingConfig.baselineOptions.map { it.progressionStyle })
    }

    @Test fun actualPermissionSnapshotsClearRevocationAndDescribePartialContext() {
        val required = setOf("sleep", "hrv")
        val partial = onboardingPermissionSnapshot(true, true, setOf("sleep", "unrelated"), required)
        assertTrue(partial.notificationsGranted)
        assertTrue(partial.healthConnected)
        assertFalse(partial.allHealthGranted)
        assertEquals(1, partial.healthGrantedCount)
        val revoked = onboardingPermissionSnapshot(false, false, required, required)
        assertFalse(revoked.notificationsGranted)
        assertFalse(revoked.healthConnected)
        assertEquals(0, revoked.healthGrantedCount)
    }

    @Test fun localChoiceRetainsCredentialButDisablesCloudModeAndCustomFieldsRoundTrip() {
        val vm = OnboardingViewModel()
        vm.updateCloudProvider("custom", "")
        vm.updateCloudBaseUrl("https://example.test/v1")
        vm.updateCloudModelName("my-model")
        vm.updateCloudApiKey("test-api-key")
        vm.useLocalCoaching()
        assertEquals("builtin", vm.draft.value.intelligenceMode)
        assertEquals("test-api-key", vm.draft.value.cloudAiApiKey)
        assertEquals("https://example.test/v1", vm.draft.value.cloudAiBaseUrl)
        vm.useCloudCoaching()
        assertEquals("cloud_ai", vm.draft.value.intelligenceMode)
        vm.updateCloudProvider("openai", "gpt-test")
        assertEquals("https://api.openai.com/v1", onboardingCloudBaseUrl(vm.draft.value))
        assertEquals("", vm.draft.value.cloudAiBaseUrl)
        assertEquals("gpt-test", vm.draft.value.cloudAiModelName)
    }

    @Test fun completionGateRejectsConcurrentPressesAndAllowsFailureRetry() = runTest {
        val vm = OnboardingViewModel()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var commits = 0
        val first = async { runCatching { vm.completeSetup { commits++; started.complete(Unit); release.await(); error("failure") } } }
        started.await()
        assertTrue(vm.isCompleting.value)
        assertFalse(vm.completeSetup { commits++ })
        release.complete(Unit)
        assertTrue(first.await().isFailure)
        assertFalse(vm.isCompleting.value)
        assertTrue(vm.completeSetup { commits++ })
        assertFalse(vm.completeSetup { commits++ })
        assertEquals(2, commits)
    }
}
