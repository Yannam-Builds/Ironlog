package com.ironlog.app.ui.screens.body

internal fun bodyChartTimeFraction(timestamp: Long, first: Long, last: Long): Float =
    if (last <= first) 0.5f else ((timestamp.toDouble() - first.toDouble()) / (last.toDouble() - first.toDouble())).coerceIn(0.0, 1.0).toFloat()

internal fun measurementDisplayValue(valueCm: Double, unit: String, percent: Boolean = false): Double =
    if (unit == "lbs" && !percent) valueCm / 2.54 else valueCm

internal fun measurementCanonicalValue(value: Double, unit: String, percent: Boolean = false): Double =
    if (unit == "lbs" && !percent) value * 2.54 else value

internal fun validMeasurementValue(value: Double, percent: Boolean = false): Boolean =
    value.isFinite() && value > 0 && (!percent || value <= 100)
