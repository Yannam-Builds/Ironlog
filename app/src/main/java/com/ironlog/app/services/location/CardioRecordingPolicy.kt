package com.ironlog.app.services.location

import com.ironlog.app.domain.cardio.*

/** Shared by UI/service preflight; monotonic age is only meaningful within one boot. */
object CardioRecordingPolicy {
    fun owns(ownerUid: String?, requestedUid: String): Boolean =
        !ownerUid.isNullOrBlank() && ownerUid == requestedUid

    /** Close a still-live durable owner at its last observation before reacquiring GPS.
     * Automatic stops keep active time open, so they require the same outage closure as recording.
     */
    fun interruptionForStoppedSource(session: CardioSession, commandUid: String): CardioCommand? {
        if (session.status !in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) return null
        val checkpoint = session.lastDurableCheckpoint ?: session.events.lastOrNull()?.clock ?: return null
        return CardioCommand(session.sessionUid, commandUid, CardioCommandType.INTERRUPT, checkpoint)
    }

    fun fixReady(sample: CardioRouteSample?, now: CardioClock): Boolean = sample != null &&
        sample.bootCount == now.bootCount &&
        now.elapsedRealtimeMs - sample.elapsedRealtimeMs in 0..10000 &&
        sample.accuracyMeters.isFinite() && sample.accuracyMeters in 0.0..25.0 &&
        sample.latitude.isFinite() && sample.latitude in -90.0..90.0 &&
        sample.longitude.isFinite() && sample.longitude in -180.0..180.0
}

/** Fresh, precise, plausible fixes only. Missing evidence resets dwell; it is never a stop. */
class CardioAutoPauseDetector {
    private var previous: CardioRouteSample? = null
    private var candidateSince: Long? = null
    private var candidateStatus: CardioStatus? = null
    fun reset() { previous = null; candidateSince = null; candidateStatus = null }

    fun observe(sport: CardioSport, status: CardioStatus, sample: CardioRouteSample, now: CardioClock): CardioCommandType? {
        if (!sport.isOutdoor || status !in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED) ||
            !CardioRecordingPolicy.fixReady(sample, now) || sample.accuracyMeters > 10.0 || !RouteQualityPolicy.isValid(sample)) { reset(); return null }
        val before = previous
        previous = sample
        if (before == null || before.bootCount != sample.bootCount ||
            sample.elapsedRealtimeMs - before.elapsedRealtimeMs !in 1..5000 ||
            RouteQualityPolicy.classify(sample, before, sport, now).quality != CardioPointQuality.ACCEPTED) {
            candidateSince = null; candidateStatus = null; return null
        }
        val speed = sample.speedMetersPerSecond ?: run { candidateSince = null; candidateStatus = null; return null }
        val stop = when (sport) { CardioSport.RUN -> 0.8; CardioSport.WALK -> 0.5; CardioSport.BIKE -> 1.4; else -> return null }
        val qualifies = if (status == CardioStatus.RECORDING) speed < stop else speed > stop + 0.5
        if (!qualifies) { candidateSince = null; candidateStatus = null; return null }
        if (candidateStatus != status || candidateSince == null) { candidateSince = sample.elapsedRealtimeMs; candidateStatus = status; return null }
        val dwell = if (status == CardioStatus.RECORDING) 5000 else 3000
        if (sample.elapsedRealtimeMs - candidateSince!! < dwell) return null
        candidateSince = null; candidateStatus = null
        return if (status == CardioStatus.RECORDING) CardioCommandType.AUTO_PAUSE else CardioCommandType.AUTO_RESUME
    }
}
