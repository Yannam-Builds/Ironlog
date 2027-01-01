package com.ironlog.app.ui.components.map

import com.ironlog.app.domain.cardio.CardioRouteSample
import kotlin.math.*

internal data class MapTravelState(val moving: Boolean = false, val bearing: Double? = null)

/** Display-only movement evidence. Device rotation never creates movement votes. */
internal class MapTravelMotion {
    private var previous: CardioRouteSample? = null
    private var anchor: CardioRouteSample? = null
    private var votes = 0
    private var lastMotionAt: Long? = null
    private var derivedCourse: Double? = null
    private var state = MapTravelState()

    fun observe(sample: CardioRouteSample?, fresh: Boolean = true): MapTravelState {
        if (!fresh || sample == null || sample.bootCount < 0 || sample.elapsedRealtimeMs < 0 ||
            !MapCoordinate(sample.latitude, sample.longitude).valid || !sample.accuracyMeters.isFinite() ||
            sample.accuracyMeters !in 0.0..25.0) return reset()
        val old = previous ?: return reset(sample)
        if (old.bootCount != sample.bootCount) return reset(sample)
        if (sample.elapsedRealtimeMs <= old.elapsedRealtimeMs) return state
        val interval = sample.elapsedRealtimeMs - old.elapsedRealtimeMs
        val recentDistance = distance(old, sample)
        if (interval > 5000 || recentDistance > 100) return reset(sample)
        previous = sample
        if (anchor == null || sample.elapsedRealtimeMs - requireNotNull(anchor).elapsedRealtimeMs > 6000) anchor = old
        val origin = requireNotNull(anchor)
        val seconds = (sample.elapsedRealtimeMs - origin.elapsedRealtimeMs) / 1000.0
        val displacement = distance(origin, sample)
        val speed = sample.speedMetersPerSecond?.takeIf { it.isFinite() && it in 0.0..60.0 }
        val candidate = if (displacement >= 1.5) bearing(origin, sample) else null
        val directionConsistent = candidate != null && (derivedCourse == null ||
            abs(delta(requireNotNull(derivedCourse), candidate)) <= 50)
        val evidence = if (speed != null) speed >= .8 && recentDistance >= .4 &&
                displacement >= max(1.5, min(origin.accuracyMeters, sample.accuracyMeters) * .3)
            else seconds >= 2 && recentDistance >= .5 && displacement >= max(3.0, max(origin.accuracyMeters, sample.accuracyMeters) * .75) &&
                displacement / seconds in .8..40.0 && directionConsistent
        if (candidate != null) derivedCourse = candidate
        votes = if (evidence) votes + 1 else 0
        if (evidence || (state.moving && speed != null && speed >= .5 && recentDistance >= .5)) {
            lastMotionAt = sample.elapsedRealtimeMs
        }
        val moving = votes >= 2 || (state.moving && lastMotionAt?.let { sample.elapsedRealtimeMs - it < 2000 } == true)
        if (!moving) { state = MapTravelState(); return state }
        val recentCourse = if (recentDistance >= max(1.5, sample.accuracyMeters * .35)) bearing(old, sample) else null
        val course = if (evidence || (recentDistance >= .5 && speed?.let { it >= .5 } == true))
            sample.bearingDegrees?.takeIf { it.isFinite() && it in 0.0..360.0 } ?: recentCourse ?: candidate ?: state.bearing
            else state.bearing
        state = MapTravelState(true, course?.let { next -> state.bearing?.let { MapDisplayMotion.bearing(it, next, .65) } ?: next })
        return state
    }

    private fun reset(sample: CardioRouteSample? = null): MapTravelState {
        previous = sample; anchor = sample; votes = 0; lastMotionAt = null; derivedCourse = null
        state = MapTravelState()
        return state
    }

    companion object {
        private fun delta(from: Double, to: Double) = ((to - from + 540) % 360) - 180
        /** GPS course anchors travel; gyro-assisted rotation can anticipate only a small bounded change. */
        fun fusedBearing(gps: Double, sensorAtFix: Double?, sensorNow: Double?): Double {
            val correction = if (sensorAtFix?.isFinite() == true && sensorNow?.isFinite() == true)
                (delta(sensorAtFix, sensorNow) * .2).coerceIn(-8.0, 8.0) else 0.0
            return MapDisplayMotion.bearing(gps, gps + correction, 1.0)
        }
        private fun distance(a: CardioRouteSample, b: CardioRouteSample): Double {
            val lat = Math.toRadians(b.latitude - a.latitude)
            val lon = Math.toRadians(b.longitude - a.longitude)
            val h = sin(lat / 2).pow(2) + cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(lon / 2).pow(2)
            return 6371008.8 * 2 * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }
        private fun bearing(a: CardioRouteSample, b: CardioRouteSample): Double {
            val lat1 = Math.toRadians(a.latitude); val lat2 = Math.toRadians(b.latitude)
            val lon = Math.toRadians(b.longitude - a.longitude)
            return (Math.toDegrees(atan2(sin(lon) * cos(lat2), cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(lon))) + 360) % 360
        }
    }
}
