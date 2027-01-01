package com.ironlog.app.domain.gamification

import com.ironlog.app.ui.model.HistoryEntry
import java.time.Instant
import java.time.ZoneId

/** Minute ticks refresh presentation. Persist only when clock passage changes durable evidence. */
internal fun nextLedgerPersistenceBoundary(history: List<HistoryEntry>, now: Instant, zone: ZoneId): Instant {
    var next = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
    history.forEach { workout ->
        val at = parseHistoryInstant(workout.date, zone) ?: return@forEach
        if (at.isAfter(now) && at.isBefore(next)) next = at
        // The recent-integrity window includes its lower boundary, so expiry is one ms later.
        val expires = runCatching { at.plusSeconds(90L * 86400).plusMillis(1) }.getOrNull()
        if (expires != null && expires.isAfter(now) && expires.isBefore(next)) next = expires
    }
    return next
}

