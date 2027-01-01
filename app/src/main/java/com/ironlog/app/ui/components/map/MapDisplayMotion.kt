package com.ironlog.app.ui.components.map

/** Presentation only. Never writes or extrapolates recorded GPS evidence. */
internal object MapDisplayMotion {
    private fun wrap(value: Double) = ((value % 360.0) + 360.0) % 360.0
    fun position(from: MapCoordinate, to: MapCoordinate, progress: Double): MapCoordinate {
        require(from.valid && to.valid)
        val t = if (progress.isFinite()) progress.coerceIn(0.0, 1.0) else 0.0
        if (t == 0.0) return from
        if (t == 1.0) return to
        val longitude = from.longitude + (wrap(to.longitude - from.longitude + 180.0) - 180.0) * t
        return MapCoordinate(from.latitude + (to.latitude - from.latitude) * t, wrap(longitude + 180.0) - 180.0)
    }
    fun bearing(from: Double, to: Double, progress: Double): Double =
        wrap(from + (wrap(to - from + 180.0) - 180.0) * progress.coerceIn(0.0, 1.0))
    fun trueHeading(magnetic: Double, declination: Double): Double? =
        if (magnetic.isFinite() && declination.isFinite()) wrap(magnetic + declination) else null
    fun durationMs(intervalMs: Long, distanceMeters: Double): Int =
        if (intervalMs <= 0 || intervalMs > 10000 || !distanceMeters.isFinite() || distanceMeters > 100) 0
        else (intervalMs * .85).toInt().coerceIn(300, 1800)
}
