package com.ironlog.app.ui.screens.onboarding

import com.ironlog.app.util.formatWeightFromKg

internal const val ONBOARDING_RUN_BENCHMARK_METERS = 1609.344
internal fun onboardingRunBenchmarkLabel(weightUnit: String): String =
    if (weightUnit == "lbs") "1-mile run" else "1.61 km run (1 mile)"

internal fun onboardingWeightLabel(canonicalKg: Int, unit: String): String =
    if (canonicalKg <= 0) "Not provided" else formatWeightFromKg(canonicalKg.toDouble(), unit)

/** Suggestions are wheel positions only; opening or cancelling never confirms them. */
internal fun onboardingWeightPickerInitial(claimedValue: Int, suggestion: Int): Int =
    claimedValue.takeIf { it > 0 } ?: suggestion

internal data class OnboardingPermissionSnapshot(
    val notificationsGranted: Boolean,
    val healthConnected: Boolean,
    val allHealthGranted: Boolean,
    val healthGrantedCount: Int,
)

internal fun onboardingPermissionSnapshot(
    notificationsEnabled: Boolean,
    healthAvailable: Boolean,
    granted: Set<String>,
    supported: Set<String>,
): OnboardingPermissionSnapshot {
    val count = if (healthAvailable) granted.intersect(supported).size else 0
    return OnboardingPermissionSnapshot(notificationsEnabled, count > 0,
        healthAvailable && supported.isNotEmpty() && count == supported.size, count)
}

internal fun onboardingCloudBaseUrl(draft: OnboardingDraft): String {
    val provider = OnboardingConfig.providerFor(draft.cloudAiProviderPreset)
    return if (provider == OnboardingConfig.AiProvider.CUSTOM) draft.cloudAiBaseUrl.trim() else provider.baseUrl
}
