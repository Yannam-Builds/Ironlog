package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.ui.screens.body.photoBodyweightTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.ZoneOffset

class BodyTrackingDataPreservationTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun deletingWeightKeepsOtherMeasurementsAndPhotoTagsUseTheirOwnDate(): Unit = runBlocking {
        MyObjectBox.builder().directory(folder.newFolder()).build().use { store ->
            val repo = BodyMeasurementRepository(store)
            val january = Instant.parse("2026-01-10T10:00:00Z").toEpochMilli()
            val old = repo.addBodyMeasurement(BodyMeasurementInput(measuredAt = january, bodyweight = 80.0, waist = 90.0, notes = "{\"hips\":100}"))
            repo.addBodyMeasurement(BodyMeasurementInput(measuredAt = january + 20 * 86_400_000L, bodyweight = 99.0))
            assertEquals(80.0, photoBodyweightTag(january, store, ZoneOffset.UTC, january + 30 * 86_400_000L)!!, 0.0)
            assertNull(photoBodyweightTag(january - 30 * 86_400_000L, store, ZoneOffset.UTC, january + 30 * 86_400_000L))
            repo.deleteBodyWeightOnly(old.uid)
            val kept = store.boxFor(BodyMeasurementEntity::class.java).get(old.objectBoxId)
            assertNotNull(kept); assertNull(kept.bodyweight); assertEquals(90.0, kept.waist!!, 0.0)
            assertEquals(old.uid, kept.uid); assertEquals("{\"hips\":100}", kept.notes)
        }
    }
}
