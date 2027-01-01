package com.ironlog.app.ui.screens.body

import com.ironlog.app.data.objectbox.*
import io.objectbox.BoxStore
import java.time.Instant
import java.time.ZoneId

/** Latest real log in the photo date or preceding seven calendar days; never today's profile fallback. */
internal fun photoBodyweightTag(takenAt: Long, store: BoxStore = ObjectBox.store, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): Double? {
    val day = Instant.ofEpochMilli(takenAt).atZone(zone).toLocalDate()
    val from = day.minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
    val until = minOf(now, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1)
    if (until < from) return null
    return store.callInReadTx { store.boxFor(BodyMeasurementEntity::class.java).query(BodyMeasurementEntity_.measuredAt.between(from, until))
        .orderDesc(BodyMeasurementEntity_.measuredAt).build().use { it.find() }
        .firstNotNullOfOrNull { row -> row.bodyweight?.takeIf { it.isFinite() && it > 0 && it <= 1000 } }
    }
}
