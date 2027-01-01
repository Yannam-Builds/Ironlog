package com.ironlog.app.ui.screens.plans

import com.ironlog.app.domain.training.RepTarget

internal fun planTargetInputError(input: String, trackingType: String): String? {
    return if (trackingType.startsWith("duration")) {
        if (input.toDoubleOrNull()?.let { it.isFinite() && it > 0.0 } == true) null
        else "Not saved. Enter a positive number of seconds."
    } else {
        if (RepTarget.parse(input) != null) null
        else "Not saved. Enter 1–1000 reps or a range such as 8–12."
    }
}
