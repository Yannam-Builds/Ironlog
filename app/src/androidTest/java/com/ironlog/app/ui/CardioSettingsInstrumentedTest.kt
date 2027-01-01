package com.ironlog.app.ui

import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.repository.*
import com.ironlog.app.domain.cardio.CardioDistanceUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CardioSettingsInstrumentedTest {
    @Test fun portablePreferencesKeepExplicitUnitsIndependentAndVoiceOptIn() = runBlocking {
        check(InstrumentationRegistry.getInstrumentation().targetContext.packageName.endsWith(".debug"))
        val repository = SettingsRepository()
        val keys = listOf(CARDIO_DISTANCE_UNIT_KEY, CARDIO_VOICE_ENABLED_KEY, "ironlog_settings")
        val old = keys.associateWith { repository.getString(it) }
        try {
            repository.removeSetting(CARDIO_DISTANCE_UNIT_KEY)
            repository.removeSetting(CARDIO_VOICE_ENABLED_KEY)
            repository.setString("ironlog_settings", """{"weightUnit":"lbs"}""", "json")
            assertEquals(CardioDistanceUnit.MILES, repository.observeCardioDistanceUnit().first())
            assertFalse(repository.observeCardioVoiceEnabled().first())
            repository.setCardioDistanceUnit(CardioDistanceUnit.KILOMETERS)
            assertEquals(CardioDistanceUnit.KILOMETERS, repository.observeCardioDistanceUnit().first())
            repository.setString("ironlog_settings", """{"weightUnit":"kg"}""", "json")
            assertEquals(CardioDistanceUnit.KILOMETERS, repository.observeCardioDistanceUnit().first())
            repository.setCardioVoiceEnabled(true)
            assertTrue(repository.observeCardioVoiceEnabled().first())
            assertEquals("true", repository.getString(CARDIO_VOICE_ENABLED_KEY))
        } finally {
            old.forEach { (key, value) -> if (value == null) repository.removeSetting(key) else repository.setString(key, value, if (key == "ironlog_settings") "json" else "string") }
        }
    }
}
