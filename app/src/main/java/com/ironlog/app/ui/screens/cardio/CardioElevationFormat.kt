package com.ironlog.app.ui.screens.cardio

import com.ironlog.app.domain.cardio.CardioDistanceUnit
import java.util.Locale
import kotlin.math.roundToLong

/**
 * CLAUDE-PHONE-008: elevation and elevation gain follow the route unit (km -> metres, miles -> feet).
 * Display only: storage stays SI metres. GPS accuracy is not routed through here and stays in metres.
 */
internal const val METERS_TO_FEET = 3.280839895

/** Rounded value and its unit label, e.g. 404 to "ft". */
internal fun cardioElevationParts(meters: Double, unit: CardioDistanceUnit): Pair<String, String> {
    val feet = unit == CardioDistanceUnit.MILES
    val value = if (feet) meters * METERS_TO_FEET else meters
    return String.format(Locale.US, "%d", value.roundToLong()) to (if (feet) "ft" else "m")
}

/** "123 m" or "404 ft". */
internal fun cardioElevationText(meters: Double, unit: CardioDistanceUnit): String =
    cardioElevationParts(meters, unit).let { (value, label) -> "$value $label" }
