package com.ironlog.app.services

import com.ironlog.app.domain.cardio.*
import org.junit.Assert.*
import org.junit.Test

class CardioVoiceCoachTest {
    private class FakeSpeech(override var available: Boolean = true) : CardioSpeechAdapter {
        val spoken = mutableListOf<String>()
        var stops = 0
        var closes = 0
        override fun speak(text: String) { spoken += text }
        override fun stop() { stops++ }
        override fun close() { closes++ }
    }
    private fun analysis(km: Int, miles: Int = 0) = CardioRouteAnalysis(
        kilometerSplits = (1..km).map { CardioSplit(it, 1000.0, 1000, 1000, true) },
        mileSplits = (1..miles).map { CardioSplit(it, 1609.344, 1000, 1000, true) })

    @Test fun attachRecoveryUnitChangesAndEnableNeverReplayOldSplits() {
        val engine = FakeSpeech()
        val voice = CardioVoiceAnnouncements(engine)
        voice.setEnabled(true)
        voice.progress(analysis(3), CardioDistanceUnit.KILOMETERS)
        assertTrue(engine.spoken.isEmpty())
        voice.progress(analysis(4), CardioDistanceUnit.KILOMETERS)
        assertEquals(listOf("4 kilometers completed"), engine.spoken)
        voice.progress(analysis(4, 2), CardioDistanceUnit.MILES)
        assertEquals(1, engine.spoken.size)
        voice.progress(analysis(5, 3), CardioDistanceUnit.MILES)
        assertEquals("3 miles completed", engine.spoken.last())
        voice.setEnabled(false)
        voice.progress(analysis(9, 5), CardioDistanceUnit.MILES)
        voice.setEnabled(true)
        voice.progress(analysis(10, 6), CardioDistanceUnit.MILES)
        assertEquals(2, engine.spoken.size)
        voice.progress(analysis(11, 7), CardioDistanceUnit.MILES)
        assertEquals("7 miles completed", engine.spoken.last())
    }

    @Test fun unavailableEngineIsNonfatalAndNeverQueuesAnnouncementsForLaterReplay() {
        val engine = FakeSpeech(false)
        val voice = CardioVoiceAnnouncements(engine)
        voice.setEnabled(true)
        voice.progress(analysis(0), CardioDistanceUnit.KILOMETERS)
        voice.progress(analysis(1), CardioDistanceUnit.KILOMETERS)
        voice.transition(CardioCommandType.AUTO_PAUSE)
        assertTrue(engine.spoken.isEmpty())
        engine.available = true
        voice.progress(analysis(1), CardioDistanceUnit.KILOMETERS)
        assertTrue(engine.spoken.isEmpty())
        voice.progress(analysis(2), CardioDistanceUnit.KILOMETERS)
        assertEquals(listOf("2 kilometers completed"), engine.spoken)
    }

    @Test fun transitionsDisableAndTeardownRespectOwnership() {
        val engine = FakeSpeech()
        val voice = CardioVoiceAnnouncements(engine)
        voice.transition(CardioCommandType.AUTO_PAUSE)
        assertTrue(engine.spoken.isEmpty())
        voice.setEnabled(true)
        voice.transition(CardioCommandType.PAUSE)
        voice.transition(CardioCommandType.AUTO_PAUSE)
        voice.transition(CardioCommandType.AUTO_RESUME)
        assertEquals(listOf("Activity automatically paused", "Activity resumed"), engine.spoken)
        voice.setEnabled(false)
        assertEquals(1, engine.stops)
        voice.transition(CardioCommandType.AUTO_PAUSE)
        voice.close(); voice.close()
        assertEquals(1, engine.closes)
        voice.setEnabled(true)
        voice.transition(CardioCommandType.AUTO_RESUME)
        assertEquals(2, engine.spoken.size)
    }
}
