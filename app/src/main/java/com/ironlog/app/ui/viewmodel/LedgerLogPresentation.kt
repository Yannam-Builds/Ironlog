package com.ironlog.app.ui.viewmodel

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun chronologicalXpLogs(entries: List<XpLogEntry>): List<XpLogEntry> =
    entries.sortedWith(compareByDescending<XpLogEntry> { it.occurredAt != null }
        .thenByDescending { it.occurredAt }.thenBy { it.sourceId })

internal fun ledgerEventDateLabel(epochMs: Long?, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
    epochMs?.let { runCatching {
        DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", locale).format(Instant.ofEpochMilli(it).atZone(zone))
    }.getOrNull() } ?: "Date unavailable"
