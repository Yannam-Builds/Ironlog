package com.ironlog.app.ui.screens.history

import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.ui.model.HistoryEntry
import java.time.ZoneId
import java.util.Locale

/** Compare repeated sessions across the complete history, independent of visible filters/months. */
internal fun previousComparableWorkout(
    current: HistoryEntry,
    history: List<HistoryEntry>,
    zone: ZoneId = ZoneId.systemDefault(),
): HistoryEntry? {
    val at = parseHistoryInstant(current.date, zone) ?: return null
    fun normalizedName(value: String) = value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    val day = current.planDayUid?.takeIf(String::isNotBlank)
    val name = normalizedName(current.name)
    return history.asSequence().filter { candidate ->
        candidate.id != current.id && if (day != null && !candidate.planDayUid.isNullOrBlank()) {
            candidate.planDayUid == day
        } else name.isNotBlank() && normalizedName(candidate.name) == name
    }.mapNotNull { candidate ->
        parseHistoryInstant(candidate.date, zone)?.takeIf { it < at }?.let { candidate to it }
    }.maxByOrNull { it.second }?.first
}
