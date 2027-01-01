package com.ironlog.app.domain.cardio

/**
 * Conservative v1 policy, independently specified rather than copied from another recorder.
 * 25m maximum horizontal uncertainty, 15s stale/dropout boundary, 2s future-clock tolerance;
 * run 15m/s and bike 35m/s ceilings allow fast sport movement while rejecting teleports.
 * A rejected fix ends continuity. The writer must persist that evidence, then open a fresh segment
 * for its next accepted fix (with no previousAccepted argument across the rejected stretch).
 */
object RouteQualityPolicy {
    const val VERSION = 1
    const val MAX_ACCURACY_METERS = 25.0
    const val MAX_GAP_MS = 15000L
    const val FUTURE_TOLERANCE_MS = 2000L
    fun maximumSpeed(sport: CardioSport): Double = if (sport == CardioSport.BIKE) 35.0 else 15.0

    fun isValid(sample: CardioRouteSample): Boolean = sample.latitude.isFinite() && sample.latitude in -90.0..90.0 &&
        sample.longitude.isFinite() && sample.longitude in -180.0..180.0 &&
        sample.accuracyMeters.isFinite() && sample.accuracyMeters >= 0 && sample.elapsedRealtimeMs >= 0 &&
        (sample.altitudeMeters == null || sample.altitudeMeters.isFinite()) &&
        (sample.verticalAccuracyMeters == null || sample.verticalAccuracyMeters.isFinite() && sample.verticalAccuracyMeters >= 0) &&
        (sample.speedMetersPerSecond == null || sample.speedMetersPerSecond.isFinite() && sample.speedMetersPerSecond >= 0) &&
        (sample.bearingDegrees == null || sample.bearingDegrees.isFinite() && sample.bearingDegrees in 0.0..360.0)

    fun classify(sample: CardioRouteSample, previousAccepted: CardioRouteSample?, sport: CardioSport, receivedAt: CardioClock): CardioQualityDecision {
        fun reject(reason: CardioPointQuality) = CardioQualityDecision(reason, true)
        if (!isValid(sample)) return reject(CardioPointQuality.INVALID)
        if (sample.accuracyMeters > MAX_ACCURACY_METERS) return reject(CardioPointQuality.POOR_ACCURACY)
        val age = if (sample.bootCount == receivedAt.bootCount) receivedAt.elapsedRealtimeMs - sample.elapsedRealtimeMs
            else receivedAt.timestampEpochMs - sample.timestampEpochMs
        if (age < -FUTURE_TOLERANCE_MS) return reject(CardioPointQuality.FUTURE)
        if (age > MAX_GAP_MS) return reject(CardioPointQuality.STALE)
        val previous = previousAccepted ?: return CardioQualityDecision(CardioPointQuality.ACCEPTED, true)
        if (if (sample.bootCount == previous.bootCount) sample.elapsedRealtimeMs <= previous.elapsedRealtimeMs
            else sample.timestampEpochMs <= previous.timestampEpochMs) return reject(CardioPointQuality.OUT_OF_ORDER)
        if (sample.bootCount != previous.bootCount) return CardioQualityDecision(CardioPointQuality.ACCEPTED, true)
        val duration = sample.elapsedRealtimeMs - previous.elapsedRealtimeMs
        if (duration > MAX_GAP_MS) return CardioQualityDecision(CardioPointQuality.ACCEPTED, true)
        val distance = CardioMetricsEngine.geodesicMeters(previous, sample)
        val allowance = previous.accuracyMeters + sample.accuracyMeters
        if (distance > maximumSpeed(sport) * duration / 1000.0 + allowance) return reject(CardioPointQuality.IMPLAUSIBLE_JUMP)
        return CardioQualityDecision(CardioPointQuality.ACCEPTED, false)
    }
}
