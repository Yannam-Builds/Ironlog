package com.ironlog.app.domain.cardio

enum class CardioSport(val displayName: String, val isOutdoor: Boolean, val usesPace: Boolean, val shortLabel: String) {
    RUN("Run", true, true, "R"), BIKE("Bike", true, false, "B"), WALK("Walk", true, true, "W"),
    TREADMILL("Treadmill", false, true, "T"), STATIONARY_BIKE("Stationary Bike", false, false, "SB"),
    ROWER("Rower", false, false, "RW"), STAIRMASTER("StairMaster", false, false, "SM")
}
enum class CardioStatus { PREPARING, RECORDING, AUTOPAUSED, PAUSED, INTERRUPTED, FINALIZING, COMPLETED, DISCARDED }
enum class CardioCommandType { START, PAUSE, RESUME, AUTO_PAUSE, AUTO_RESUME, INTERRUPT, FINISH, COMPLETE, DISCARD }
enum class CardioPointQuality { ACCEPTED, INVALID, POOR_ACCURACY, STALE, FUTURE, OUT_OF_ORDER, IMPLAUSIBLE_JUMP }
enum class CardioDistanceUnit(val meters: Double) { KILOMETERS(1000.0), MILES(1609.344) }

/** UTC is chronology/export evidence. elapsedRealtime is comparable only within one boot. */
data class CardioClock(val timestampEpochMs: Long, val elapsedRealtimeMs: Long, val bootCount: Int)

data class CardioRouteSample(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val timestampEpochMs: Long,
    val elapsedRealtimeMs: Long,
    val bootCount: Int,
    val altitudeMeters: Double? = null,
    val verticalAccuracyMeters: Double? = null,
    val speedMetersPerSecond: Double? = null,
    val bearingDegrees: Double? = null,
) {
    val clock: CardioClock get() = CardioClock(timestampEpochMs, elapsedRealtimeMs, bootCount)
}

data class CardioTrackPoint(
    val sessionUid: String,
    val sequence: Long,
    val segmentIndex: Int,
    val sample: CardioRouteSample,
    val quality: CardioPointQuality,
    val qualityVersion: Int = RouteQualityPolicy.VERSION,
)

data class CardioCommand(val sessionUid: String, val commandUid: String, val type: CardioCommandType, val clock: CardioClock)
data class CardioSessionEvent(val sessionUid: String, val commandUid: String, val type: CardioCommandType, val clock: CardioClock)

/**
 * The serialized persistence owner enforces unique (sessionUid, commandUid) in its durable event
 * journal and unique (sessionUid, sequence) for samples. The reducer keeps only 128 recent command
 * identities; archival deduplication/pruning belongs to that owner, not this in-memory cache.
 * Events are retained as timing evidence and are never silently pruned by the reducer.
 */
data class CardioSession(
    val sessionUid: String,
    val sport: CardioSport,
    val status: CardioStatus = CardioStatus.PREPARING,
    val preparedAt: CardioClock? = null,
    val startedAt: CardioClock? = null,
    val endedAt: CardioClock? = null,
    val lastDurableCheckpoint: CardioClock? = null,
    val segmentIndex: Int = 0,
    val events: List<CardioSessionEvent> = emptyList(),
    val recentAppliedCommandUids: List<String> = emptyList(),
)

data class CardioQualityDecision(val quality: CardioPointQuality, val startsNewSegment: Boolean, val version: Int = RouteQualityPolicy.VERSION)
data class CardioMetrics(
    val distanceMeters: Double,
    val elapsedDurationMs: Long,
    val activeDurationMs: Long,
    val movingDurationMs: Long? = null,
    val elevationGainMeters: Double? = null,
    val calculationVersion: Int = CardioMetricsEngine.VERSION,
) {
    val averageSpeedMetersPerSecond: Double get() = if (activeDurationMs > 0) distanceMeters * 1000.0 / activeDurationMs else 0.0
    val averagePaceSecondsPerKm: Double? get() = if (distanceMeters > 0 && activeDurationMs > 0) activeDurationMs / distanceMeters else null
    fun paceSecondsPerUnit(unit: CardioDistanceUnit): Double? = averagePaceSecondsPerKm?.times(unit.meters / 1000.0)
    fun movingPaceSecondsPerUnit(unit: CardioDistanceUnit): Double? = movingDurationMs?.takeIf { it > 0 && distanceMeters > 0 }?.let { it / 1000.0 * unit.meters / distanceMeters }
    fun movingSpeedPerHour(unit: CardioDistanceUnit): Double? = movingDurationMs?.takeIf { it > 0 }?.let { distanceMeters * 3600000.0 / it / unit.meters }
    fun speedPerHour(unit: CardioDistanceUnit): Double = averageSpeedMetersPerSecond * 3600.0 / unit.meters
}

data class CardioSplit(
    val index: Int,
    val distanceMeters: Double,
    val activeDurationMs: Long,
    val elapsedDurationMs: Long,
    val complete: Boolean,
    val calculationVersion: Int = CardioMetricsEngine.VERSION,
)

internal fun cardioDurationMs(from: CardioClock, to: CardioClock): Long =
    (if (from.bootCount == to.bootCount) to.elapsedRealtimeMs - from.elapsedRealtimeMs
    else to.timestampEpochMs - from.timestampEpochMs).coerceAtLeast(0)

/** Completed unit boundary located on the same accepted edge used for its split time. */
data class CardioSplitBoundary(val index: Int, val latitude: Double, val longitude: Double, val clock: CardioClock)

data class CardioRouteAnalysis(
    val distanceMeters: Double = 0.0,
    val movingDurationMs: Long? = null,
    val elevationGainMeters: Double? = null,
    val liveSpeedMetersPerSecond: Double? = null,
    val kilometerSplits: List<CardioSplit> = emptyList(),
    val mileSplits: List<CardioSplit> = emptyList(),
    val kilometerBoundaries: List<CardioSplitBoundary> = emptyList(),
    val mileBoundaries: List<CardioSplitBoundary> = emptyList(),
    val evidenceEnd: CardioClock? = null,
)
