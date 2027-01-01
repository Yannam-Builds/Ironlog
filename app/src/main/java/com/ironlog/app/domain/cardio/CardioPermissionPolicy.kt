package com.ironlog.app.domain.cardio

data class CardioStartPrerequisites(
    val appVisible: Boolean,
    val fineLocation: Boolean,
    val coarseLocation: Boolean,
    val locationEnabled: Boolean,
    val playServicesAvailable: Boolean,
)

enum class CardioStartBlocker {
    NONE, APP_NOT_VISIBLE, LOCATION_PERMISSION_REQUIRED, PRECISE_LOCATION_REQUIRED,
    LOCATION_SERVICES_DISABLED, LOCATION_PROVIDER_UNAVAILABLE,
}

/** Checked on each visible start/resume action; notification permission is optional. */
object CardioPermissionPolicy {
    fun blocker(prerequisites: CardioStartPrerequisites): CardioStartBlocker = with(prerequisites) {
        when {
            !appVisible -> CardioStartBlocker.APP_NOT_VISIBLE
            !fineLocation && !coarseLocation -> CardioStartBlocker.LOCATION_PERMISSION_REQUIRED
            !fineLocation -> CardioStartBlocker.PRECISE_LOCATION_REQUIRED
            !locationEnabled -> CardioStartBlocker.LOCATION_SERVICES_DISABLED
            !playServicesAvailable -> CardioStartBlocker.LOCATION_PROVIDER_UNAVAILABLE
            else -> CardioStartBlocker.NONE
        }
    }
}
