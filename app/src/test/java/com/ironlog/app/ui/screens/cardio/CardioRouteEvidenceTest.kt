package com.ironlog.app.ui.screens.cardio

import com.ironlog.app.data.export.CardioGpxExporter
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.data.export.RouteShareRedactor
import com.ironlog.app.domain.cardio.*
import org.junit.Assert.*
import org.junit.Test

class CardioRouteEvidenceTest {
    @Test fun `auto paused raw samples remain stored but never enter map preview or GPX`() {
        fun clock(second: Long) = CardioClock(100000 + second * 1000, second * 1000, 1)
        val uid = "display"
        val session = CardioSession(uid, CardioSport.RUN, CardioStatus.COMPLETED,
            startedAt = clock(0), endedAt = clock(60), events = listOf(
                CardioSessionEvent(uid, "start", CardioCommandType.START, clock(0)),
                CardioSessionEvent(uid, "auto-pause", CardioCommandType.AUTO_PAUSE, clock(20)),
                CardioSessionEvent(uid, "auto-resume", CardioCommandType.AUTO_RESUME, clock(40)),
                CardioSessionEvent(uid, "finish", CardioCommandType.FINISH, clock(60))))
        val raw = listOf(0L, 10L, 30L, 40L, 50L).mapIndexed { index, second ->
            CardioTrackPoint(uid, index.toLong(), 0,
                CardioRouteSample(52.0, if (second == 30L) 22.999 else 21.0 + second * 0.001,
                    5.0, clock(second).timestampEpochMs, clock(second).elapsedRealtimeMs, 1), CardioPointQuality.ACCEPTED)
        }
        val display = CardioMetricsEngine.recordingPoints(session, raw)
        assertEquals(CardioPointQuality.ACCEPTED, raw[2].quality)
        assertTrue(raw.all { it.segmentIndex == 0 })
        assertFalse(display.filter { it.quality == CardioPointQuality.ACCEPTED }.any { it.sample.longitude == 22.999 })
        val segments = cardioRouteSegments(display)
        assertEquals(2, segments.size)
        assertTrue(segments.flatten().none { it.longitude == 22.999 })
        val xml = CardioGpxExporter.export(display, "Route", RoutePrivacyChoice.FULL_ROUTE)
        assertFalse(xml.contains("22.999"))
        assertTrue(RouteShareRedactor.redact(display).segments.flatten().none { it.sample.longitude == 22.999 })
    }
}
