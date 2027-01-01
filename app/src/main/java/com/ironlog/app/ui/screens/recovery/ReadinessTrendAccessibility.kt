package com.ironlog.app.ui.screens.recovery

/** Null means no estimate; a genuine zero remains a measured workload estimate. */
internal fun readinessTrendDescription(trend: List<Pair<String, Int?>>): String =
    "Reconstructed readiness estimates. " + trend.joinToString("; ") { (date, score) ->
        "$date: " + (score?.let { "$it out of 100" } ?: "No estimate")
    }
