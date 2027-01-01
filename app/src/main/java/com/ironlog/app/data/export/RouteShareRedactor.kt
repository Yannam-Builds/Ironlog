package com.ironlog.app.data.export

import com.ironlog.app.domain.cardio.*
import kotlin.math.*

enum class RoutePrivacyChoice { SUMMARY_ONLY, ENDPOINT_HIDDEN, FULL_ROUTE }
data class RedactedRoute(val segments: List<List<CardioTrackPoint>>, val startMarker: CardioTrackPoint? = null, val endMarker: CardioTrackPoint? = null)

/** One geometry policy for shared GPX and map previews. Hidden coordinates never enter its output. */
object RouteShareRedactor {
    private const val EARTH = 6371008.8
    fun redact(points: List<CardioTrackPoint>, radiusMeters: Double = 200.0): RedactedRoute {
        require(radiusMeters.isFinite() && radiusMeters > 0)
        val accepted = points.sortedBy { it.sequence }.filter(::valid)
        if (accepted.isEmpty()) return RedactedRoute(emptyList())
        val zones = listOf(accepted.first(), accepted.last())
        return RedactedRoute(segments(points) { p -> zones.any { distance(p, it) <= radiusMeters } }
            .flatMap { segment ->
                val chunks = mutableListOf<List<CardioTrackPoint>>()
                var chunk = mutableListOf<CardioTrackPoint>()
                for (p in segment) {
                    if (chunk.isNotEmpty() && zones.any { crossesZone(chunk.last(), p, it, radiusMeters) }) {
                        chunks.add(chunk); chunk = mutableListOf()
                    }
                    chunk.add(p)
                }
                if (chunk.isNotEmpty()) chunks.add(chunk)
                chunks
            })
    }
    internal fun valid(p: CardioTrackPoint) = p.quality == CardioPointQuality.ACCEPTED &&
        p.sample.latitude.isFinite() && p.sample.longitude.isFinite() &&
        p.sample.latitude in -90.0..90.0 && p.sample.longitude in -180.0..180.0
    internal fun segments(points: List<CardioTrackPoint>, hidden: (CardioTrackPoint) -> Boolean = { false }): List<List<CardioTrackPoint>> {
        val result = mutableListOf<List<CardioTrackPoint>>()
        var chunk = mutableListOf<CardioTrackPoint>()
        fun close() { if (chunk.isNotEmpty()) result.add(chunk); chunk = mutableListOf() }
        for (p in points.sortedBy { it.sequence }) {
            if (!valid(p) || hidden(p)) { close(); continue }
            val previous = chunk.lastOrNull()
            if (previous != null && (previous.sessionUid != p.sessionUid || previous.segmentIndex != p.segmentIndex ||
                p.sequence != previous.sequence + 1 || p.sample.bootCount != previous.sample.bootCount ||
                p.sample.elapsedRealtimeMs <= previous.sample.elapsedRealtimeMs)) close()
            chunk.add(p)
        }
        close()
        return result
    }
    private fun angle(a: CardioTrackPoint, b: CardioTrackPoint): Double {
        val lat1 = Math.toRadians(a.sample.latitude); val lat2 = Math.toRadians(b.sample.latitude)
        val dlat = lat2-lat1; val dlon = Math.toRadians(b.sample.longitude-a.sample.longitude)
        return 2 * asin(sqrt((sin(dlat/2).pow(2) + cos(lat1)*cos(lat2)*sin(dlon/2).pow(2)).coerceIn(0.0,1.0)))
    }
    internal fun distance(a: CardioTrackPoint,b: CardioTrackPoint) = angle(a,b)*EARTH
    private fun bearing(a: CardioTrackPoint,b: CardioTrackPoint): Double {
        val x = Math.toRadians(a.sample.latitude); val y = Math.toRadians(b.sample.latitude)
        val d = Math.toRadians(b.sample.longitude-a.sample.longitude)
        return atan2(sin(d)*cos(y), cos(x)*sin(y)-sin(x)*cos(y)*cos(d))
    }
    internal fun crossesZone(a: CardioTrackPoint,b: CardioTrackPoint,c: CardioTrackPoint,r: Double): Boolean {
        val length = angle(a,b)
        if (length == 0.0) return distance(a,c) <= r
        if (length >= Math.PI - 1e-6) return true
        val ac = angle(a,c); val delta = bearing(a,c)-bearing(a,b)
        val cross = asin((sin(ac)*sin(delta)).coerceIn(-1.0,1.0))
        val along = atan2(sin(ac)*cos(delta), cos(ac))
        return along in 0.0..length && abs(cross)*EARTH <= r
    }
}
