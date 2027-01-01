package com.ironlog.app.data.export

import com.ironlog.app.domain.cardio.CardioTrackPoint
import java.time.Instant

object CardioGpxExporter {
    fun export(points: List<CardioTrackPoint>, title: String, privacyChoice: RoutePrivacyChoice = RoutePrivacyChoice.ENDPOINT_HIDDEN): String {
        val segments = when (privacyChoice) {
            RoutePrivacyChoice.SUMMARY_ONLY -> emptyList()
            RoutePrivacyChoice.ENDPOINT_HIDDEN -> RouteShareRedactor.redact(points).segments
            RoutePrivacyChoice.FULL_ROUTE -> RouteShareRedactor.segments(points)
        }
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\" creator=\"IronLog\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>")
            append(escape(title)); append("</name>")
            segments.forEach { segment ->
                append("<trkseg>")
                segment.forEach { p ->
                    append("<trkpt lat=\""); append(p.sample.latitude); append("\" lon=\""); append(p.sample.longitude); append("\">")
                    p.sample.altitudeMeters?.takeIf { it.isFinite() }?.let { append("<ele>"); append(it); append("</ele>") }
                    append("<time>"); append(Instant.ofEpochMilli(p.sample.timestampEpochMs)); append("</time></trkpt>")
                }
                append("</trkseg>")
            }
            append("</trk></gpx>")
        }
    }
    private fun escape(value: String) = buildString {
        value.codePoints().forEach { cp ->
            if (cp == 9 || cp == 10 || cp == 13 || cp in 32..0xD7FF || cp in 0xE000..0xFFFD || cp in 0x10000..0x10FFFF) {
                append(when(cp) { 38 -> "&amp;"; 60 -> "&lt;"; 62 -> "&gt;"; 34 -> "&quot;"; 39 -> "&apos;"; else -> String(Character.toChars(cp)) })
            }
        }
    }
}
