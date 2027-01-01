package com.ironlog.app.data.objectbox

import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Index
import io.objectbox.annotation.Unique
import io.objectbox.annotation.ConflictStrategy

@Entity
class CardioSessionEntity {
    @Id var objectBoxId: Long = 0
    @Unique(onConflict = ConflictStrategy.FAIL) var uid: String = ""
    var sport: String = "RUN"
    @Index var status: String = "PREPARING"
    var preparedAtEpochMs: Long = 0
    var preparedElapsedRealtimeMs: Long = 0
    var preparedBootCount: Int = 0
    var startedAtEpochMs: Long? = null
    var startedElapsedRealtimeMs: Long? = null
    var startedBootCount: Int = 0
    var endedAtEpochMs: Long? = null
    var endedElapsedRealtimeMs: Long? = null
    var endedBootCount: Int = 0
    var checkpointEpochMs: Long? = null
    var checkpointElapsedRealtimeMs: Long? = null
    var checkpointBootCount: Int = 0
    var segmentIndex: Int = 0
    var nextSequence: Long = 0
    var gapPending: Boolean = true
    var distanceMeters: Double = 0.0
    var elapsedDurationMs: Long = 0
    var activeDurationMs: Long = 0
    var movingDurationMs: Long? = null
    var elevationGainMeters: Double? = null
    var calculationVersion: Int = 1
    var kilometerSplitsJson: String = "[]"
    var mileSplitsJson: String = "[]"
    var title: String = ""
    var notes: String = ""
    var imported: Boolean = false
    var importSource: String = ""
    var importBatchId: String = ""
    var createdAt: Long = 0
    var updatedAt: Long = 0
}

@Entity
class CardioTrackPointEntity {
    @Id var objectBoxId: Long = 0
    /** Length-prefixed session identity plus sequence avoids ambiguous delimiter combinations. */
    @Unique(onConflict = ConflictStrategy.FAIL) var identity: String = ""
    /** Exact raw evidence identity makes callback/batch replay harmless without losing rejects. */
    @Unique(onConflict = ConflictStrategy.FAIL) var sampleIdentity: String = ""
    @Index var sessionUid: String = ""
    @Index var sequence: Long = 0
    var segmentIndex: Int = 0
    var timestampEpochMs: Long = 0
    var elapsedRealtimeMs: Long = 0
    var bootCount: Int = 0
    var latitude: Double = 0.0
    var longitude: Double = 0.0
    var accuracyMeters: Double = 0.0
    var altitudeMeters: Double? = null
    var verticalAccuracyMeters: Double? = null
    var speedMetersPerSecond: Double? = null
    var bearingDegrees: Double? = null
    var quality: String = "INVALID"
    var qualityVersion: Int = 1
}

@Entity
class CardioSessionEventEntity {
    @Id var objectBoxId: Long = 0
    @Unique(onConflict = ConflictStrategy.FAIL) var identity: String = ""
    @Index var sessionUid: String = ""
    var commandUid: String = ""
    @Index var orderIndex: Long = 0
    var type: String = "START"
    var timestampEpochMs: Long = 0
    var elapsedRealtimeMs: Long = 0
    var bootCount: Int = 0
}
