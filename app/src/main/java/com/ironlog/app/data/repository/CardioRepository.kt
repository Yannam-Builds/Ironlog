package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.domain.cardio.*
import io.objectbox.BoxStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.util.UUID

data class CardioSavedActivity(
    val session: CardioSession,
    val metrics: CardioMetrics,
    val splits: List<CardioSplit>,
    val mileSplits: List<CardioSplit> = emptyList(),
    val title: String = "",
    val notes: String = "",
)

internal data class CardioRecordingRoute(
    val session: CardioSession? = null,
    val saved: CardioSavedActivity? = null,
    val points: List<CardioTrackPoint> = emptyList(),
    val analysis: CardioRouteAnalysis = CardioRouteAnalysis(),
    val error: String? = null,
)

/**
 * All writes, queries used to decide writes, and summary commits occur within one transaction on
 * one IO thread. The shared mutex serializes repository instances; ObjectBox serializes this with
 * other application writers. Strength creation must check cardio ownership in its own transaction.
 * No live metric is published as completed history until the summary and COMPLETE event commit.
 */
class CardioRepository(private val store: BoxStore = ObjectBox.store) {
    companion object {
        const val MAX_BATCH_SIZE = 256
        private val writer = Mutex()
        private val activeStatuses = CardioStatus.entries.filter { it != CardioStatus.COMPLETED && it != CardioStatus.DISCARDED }.map { it.name }.toSet()
        private fun identity(uid: String, part: String) = "${uid.length}:$uid$part"
    }
    private val sessions get() = store.boxFor(CardioSessionEntity::class.java)
    private val tracks get() = store.boxFor(CardioTrackPointEntity::class.java)
    private val events get() = store.boxFor(CardioSessionEventEntity::class.java)

    private suspend fun <T> transaction(block: () -> T): T = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        writer.withLock {
            var result: T? = null
            store.runInTx { result = block() }
            @Suppress("UNCHECKED_CAST") (result as T)
        }
    }
    private fun row(uid: String): CardioSessionEntity? = sessions.query(CardioSessionEntity_.uid.equal(uid)).build().use { it.findFirst() }
    private fun eventRows(uid: String): List<CardioSessionEventEntity> = events.query(CardioSessionEventEntity_.sessionUid.equal(uid))
        .order(CardioSessionEventEntity_.orderIndex).build().use { it.find() }
    private fun pointRows(uid: String): List<CardioTrackPointEntity> = tracks.query(CardioTrackPointEntity_.sessionUid.equal(uid))
        .order(CardioTrackPointEntity_.sequence).build().use { it.find() }
    private fun activeRows(): List<CardioSessionEntity> = sessions.query(CardioSessionEntity_.status.oneOf(activeStatuses.toTypedArray()))
        .build().use { it.find() }
    private fun latestPoint(uid: String): CardioTrackPointEntity? = tracks.query(CardioTrackPointEntity_.sessionUid.equal(uid))
        .orderDesc(CardioTrackPointEntity_.sequence).build().use { it.findFirst() }

    suspend fun prepare(sport: CardioSport, clock: CardioClock, uid: String = UUID.randomUUID().toString()): CardioSession = transaction {
        require(uid.isNotBlank() && clock.elapsedRealtimeMs >= 0)
        val existing = row(uid)
        if (existing != null) {
            check(existing.sport == sport.name) { "Session identity already belongs to another sport" }
            return@transaction decode(existing)
        }
        check(activeRows().isEmpty()) { "Return to or explicitly finish/discard the current cardio session" }
        val strength = store.boxFor(WorkoutEntity::class.java).query(WorkoutEntity_.status.equal("active")).build().use { it.count() > 0 }
        val activeStrengthSetting = store.boxFor(AppSettingEntity::class.java).query(AppSettingEntity_.key.equal("active_workout_id"))
            .build().use { it.findFirst() }?.value?.trim()?.trim('"').orEmpty()
        check(!strength && activeStrengthSetting.isBlank()) { "Return to or explicitly finish/discard the current strength session" }
        val entity = CardioSessionEntity().apply {
            this.uid = uid; this.sport = sport.name
            preparedAtEpochMs = clock.timestampEpochMs; preparedElapsedRealtimeMs = clock.elapsedRealtimeMs; preparedBootCount = clock.bootCount
            createdAt = clock.timestampEpochMs; updatedAt = createdAt
        }
        sessions.put(entity)
        decode(entity)
    }

    suspend fun command(command: CardioCommand): CardioSession? = transaction {
        val entity = row(command.sessionUid) ?: return@transaction null
        val after = applyCommand(entity, command)
        if (after.status == CardioStatus.DISCARDED) tracks.remove(pointRows(entity.uid))
        after
    }

    /** Back may arrive while START is queued. Check eligibility inside the same write transaction. */
    internal suspend fun cancelPreparation(command: CardioCommand): CardioSession? = transaction {
        require(command.type == CardioCommandType.DISCARD)
        val entity = row(command.sessionUid) ?: return@transaction null
        if (entity.status != CardioStatus.PREPARING.name || entity.startedAtEpochMs != null) return@transaction null
        applyCommand(entity, command).takeIf { it.status == CardioStatus.DISCARDED }
    }

    private fun applyCommand(entity: CardioSessionEntity, command: CardioCommand): CardioSession {
        val before = decode(entity)
        val duplicate = events.query(CardioSessionEventEntity_.identity.equal(identity(entity.uid, command.commandUid))).build().use { it.findFirst() }
        if (duplicate != null) return before
        val after = CardioSessionReducer.apply(before, command)
        if (after == before) return before
        val event = after.events.last()
        events.put(CardioSessionEventEntity().apply {
            identity = identity(entity.uid, event.commandUid); sessionUid = entity.uid; commandUid = event.commandUid
            orderIndex = after.events.size.toLong() - 1; type = event.type.name
            timestampEpochMs = event.clock.timestampEpochMs; elapsedRealtimeMs = event.clock.elapsedRealtimeMs; bootCount = event.clock.bootCount
        })
        entity.status = after.status.name
        entity.segmentIndex = after.segmentIndex
        if (command.type in setOf(CardioCommandType.START, CardioCommandType.RESUME, CardioCommandType.PAUSE,
                CardioCommandType.AUTO_PAUSE, CardioCommandType.AUTO_RESUME, CardioCommandType.INTERRUPT)) entity.gapPending = true
        after.startedAt?.let { entity.startedAtEpochMs = it.timestampEpochMs; entity.startedElapsedRealtimeMs = it.elapsedRealtimeMs; entity.startedBootCount = it.bootCount }
        after.endedAt?.let { entity.endedAtEpochMs = it.timestampEpochMs; entity.endedElapsedRealtimeMs = it.elapsedRealtimeMs; entity.endedBootCount = it.bootCount }
        // A command observes session ownership at this instant. Recovery supplies the old checkpoint,
        // so unobserved process/reboot time is never made active by this write.
        if (command.type != CardioCommandType.COMPLETE) checkpoint(entity, command.clock)
        entity.updatedAt = command.clock.timestampEpochMs
        sessions.put(entity)
        return decode(entity)
    }

    suspend fun appendSamples(uid: String, samples: List<CardioRouteSample>, receivedAt: CardioClock): CardioSession? = transaction {
        require(samples.size <= MAX_BATCH_SIZE) { "Cardio batches must contain at most $MAX_BATCH_SIZE samples" }
        val entity = row(uid) ?: return@transaction null
        val state = decode(entity)
        if (state.status !in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) return@transaction state
        var previous = if (samples.isEmpty() || entity.gapPending) null
            else latestPoint(uid)?.takeIf { it.quality == CardioPointQuality.ACCEPTED.name }?.toDomain()?.sample
        for (sample in samples) {
            if (!CardioSessionReducer.acceptsSample(state, uid, sample)) continue
            val rawSample = sample.toString()
            val sampleKey = identity(uid, "s2:" + java.security.MessageDigest.getInstance("SHA-256")
                .digest(rawSample.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) })
            // Preserve pre-upgrade raw-evidence keys and replay idempotency without rewriting stored rows.
            val legacyKey = identity(uid, rawSample)
            if (tracks.query(CardioTrackPointEntity_.sampleIdentity.equal(sampleKey)
                    .or(CardioTrackPointEntity_.sampleIdentity.equal(legacyKey))).build().use { it.count() > 0 }) continue
            val decision = RouteQualityPolicy.classify(sample, previous, state.sport, receivedAt)
            if (decision.quality == CardioPointQuality.ACCEPTED) {
                if (entity.gapPending || decision.startsNewSegment) {
                    if (entity.nextSequence > 0 && !entity.gapPending) entity.segmentIndex++
                    else if (entity.nextSequence > 0 && entity.gapPending && previous != null) entity.segmentIndex++
                    // Rejected evidence already advanced segment; resume advances it in the reducer.
                    entity.gapPending = false
                }
                previous = sample
            } else {
                if (!entity.gapPending) entity.segmentIndex++
                entity.gapPending = true
                previous = null
            }
            tracks.put(CardioTrackPointEntity().apply {
                identity = identity(uid, entity.nextSequence.toString()); sampleIdentity = sampleKey; sessionUid = uid
                sequence = entity.nextSequence++; segmentIndex = entity.segmentIndex
                timestampEpochMs = sample.timestampEpochMs; elapsedRealtimeMs = sample.elapsedRealtimeMs; bootCount = sample.bootCount
                latitude = sample.latitude; longitude = sample.longitude; accuracyMeters = sample.accuracyMeters
                altitudeMeters = sample.altitudeMeters; verticalAccuracyMeters = sample.verticalAccuracyMeters
                speedMetersPerSecond = sample.speedMetersPerSecond; bearingDegrees = sample.bearingDegrees
                quality = decision.quality.name; qualityVersion = decision.version
            })
        }
        if (state.status == CardioStatus.AUTOPAUSED) entity.gapPending = true
        if (receivedAt.bootCount == state.events.last().clock.bootCount && receivedAt.elapsedRealtimeMs >= (entity.checkpointElapsedRealtimeMs ?: 0)) {
            checkpoint(entity, receivedAt)
        }
        entity.updatedAt = receivedAt.timestampEpochMs
        sessions.put(entity)
        decode(entity)
    }

    suspend fun finalize(finishCommand: CardioCommand): CardioSavedActivity = transaction {
        require(finishCommand.type == CardioCommandType.FINISH)
        val entity = row(finishCommand.sessionUid) ?: error("Cardio session not found")
        if (entity.status == CardioStatus.COMPLETED.name) return@transaction saved(entity)
        var state = applyCommand(entity, finishCommand)
        check(state.status == CardioStatus.FINALIZING) { "Session is not ready to finish" }
        val points = pointRows(entity.uid).map { it.toDomain() }
        val analysis = CardioMetricsEngine.analyzeRoute(state, points)
        val metrics = CardioMetricsEngine.metricsAt(state, analysis)
        val km = analysis.kilometerSplits
        val miles = analysis.mileSplits
        entity.distanceMeters = metrics.distanceMeters; entity.elapsedDurationMs = metrics.elapsedDurationMs
        entity.activeDurationMs = metrics.activeDurationMs; entity.movingDurationMs = metrics.movingDurationMs
        entity.elevationGainMeters = metrics.elevationGainMeters; entity.calculationVersion = metrics.calculationVersion
        entity.kilometerSplitsJson = encodeSplits(km); entity.mileSplitsJson = encodeSplits(miles)
        sessions.put(entity)
        state = applyCommand(entity, CardioCommand(entity.uid, identity(finishCommand.commandUid, "complete"), CardioCommandType.COMPLETE, finishCommand.clock))
        check(state.status == CardioStatus.COMPLETED)
        saved(entity)
    }

    /** Manual machine evidence uses a local duration axis, never the phone's GPS/boot clock. */
    suspend fun saveIndoorActivity(
        uid: String, sport: CardioSport, startedAt: Long, durationMs: Long,
        distanceMeters: Double?, title: String, notes: String,
    ): CardioSavedActivity = transaction {
        require(uid.isNotBlank() && uid.length <= 256) { "Invalid activity identity" }
        require(sport in setOf(CardioSport.TREADMILL, CardioSport.STATIONARY_BIKE, CardioSport.ROWER, CardioSport.STAIRMASTER)) {
            "Select an indoor machine activity"
        }
        require(startedAt >= 0 && durationMs in 1..86_400_000L && startedAt <= Long.MAX_VALUE - durationMs) { "Enter a duration up to 24 hours" }
        require(startedAt + durationMs <= System.currentTimeMillis()) { "A completed activity cannot end in the future" }
        require(distanceMeters == null || distanceMeters.isFinite() && distanceMeters > 0) { "Distance must be positive and finite" }
        require(title.length <= 120 && notes.length <= 4000) { "Activity text is too long" }
        val distance = distanceMeters ?: 0.0 // Existing nonnullable summary uses zero when no distance was entered.
        row(uid)?.let { existing ->
            check(existing.status == CardioStatus.COMPLETED.name && existing.sport == sport.name &&
                existing.startedAtEpochMs == startedAt && existing.elapsedDurationMs == durationMs &&
                existing.distanceMeters == distance && pointRows(uid).isEmpty()) { "Activity identity already exists with different evidence" }
            return@transaction saved(existing)
        }
        check(activeRows().isEmpty()) { "Finish or discard the current cardio session first" }
        val strength = store.boxFor(WorkoutEntity::class.java).query(WorkoutEntity_.status.equal("active")).build().use { it.count() > 0 }
        val strengthSetting = store.boxFor(AppSettingEntity::class.java).query(AppSettingEntity_.key.equal("active_workout_id"))
            .build().use { it.findFirst() }?.value?.trim()?.trim('"').orEmpty()
        check(!strength && strengthSetting.isBlank()) { "Finish or discard the current strength session first" }
        val start = CardioClock(startedAt, 0, Int.MIN_VALUE)
        val end = CardioClock(startedAt + durationMs, durationMs, Int.MIN_VALUE)
        val entity = CardioSessionEntity().apply {
            this.uid = uid; this.sport = sport.name
            preparedAtEpochMs = startedAt; preparedElapsedRealtimeMs = 0; preparedBootCount = start.bootCount
            createdAt = startedAt; updatedAt = end.timestampEpochMs
            this.title = title.trim(); this.notes = notes.trim()
        }
        sessions.put(entity)
        applyCommand(entity, CardioCommand(uid, "indoor-start", CardioCommandType.START, start))
        applyCommand(entity, CardioCommand(uid, "indoor-finish", CardioCommandType.FINISH, end))
        entity.distanceMeters = distance; entity.elapsedDurationMs = durationMs; entity.activeDurationMs = durationMs
        entity.movingDurationMs = null; entity.elevationGainMeters = null
        entity.calculationVersion = CardioMetricsEngine.VERSION
        entity.kilometerSplitsJson = "[]"; entity.mileSplitsJson = "[]"
        sessions.put(entity)
        check(applyCommand(entity, CardioCommand(uid, "indoor-complete", CardioCommandType.COMPLETE, end)).status == CardioStatus.COMPLETED)
        saved(entity)
    }

    /** A replay owns one immutable read snapshot. Pages are ordered and capped before conversion.
     * The callback runs on IO and must not escape the pager or suspend while holding the read tx. */
    suspend fun <T> readReplaySnapshot(uid: String, consume: (CardioSavedActivity, (Long, Int) -> List<CardioTrackPoint>) -> T): T = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        store.callInReadTx {
            val entity = row(uid) ?: error("Saved activity no longer exists")
            check(entity.uid == uid && entity.status == CardioStatus.COMPLETED.name) { "Activity is not completed" }
            consume(saved(entity)) { offset, limit ->
                require(offset >= 0 && limit in 1..1000)
                tracks.query(CardioTrackPointEntity_.sessionUid.equal(uid)).order(CardioTrackPointEntity_.sequence)
                    .build().use { query -> query.find(offset, limit.toLong()).map { it.toDomain() } }
            }
        }
    }

    internal fun observeRecordingRoute(uid: String) = flow {
        val raw = mutableListOf<CardioTrackPoint>()
        var rowId: Long? = null
        var route = CardioRecordingRoute()
        observeEntityChanges({ store }, CardioSessionEntity::class.java, CardioTrackPointEntity::class.java).collect {
            var pointsChanged = false
            val (session, saved) = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
                store.callInReadTx {
                    val entity = row(uid)
                    if (entity?.objectBoxId != rowId || entity?.status == CardioStatus.DISCARDED.name) {
                        pointsChanged = raw.isNotEmpty()
                        raw.clear()
                        rowId = entity?.objectBoxId
                    }
                    val sequence = raw.lastOrNull()?.sequence ?: -1L
                    if (entity != null && entity.status != CardioStatus.DISCARDED.name && entity.nextSequence > sequence + 1) {
                        val appended = tracks.query(CardioTrackPointEntity_.sessionUid.equal(uid)
                            .and(CardioTrackPointEntity_.sequence.greater(sequence)))
                            .order(CardioTrackPointEntity_.sequence).build().use { query -> query.find().map { it.toDomain() } }
                        pointsChanged = pointsChanged || appended.isNotEmpty()
                        raw.addAll(appended)
                    }
                    val saved = entity?.takeIf { it.status == CardioStatus.COMPLETED.name }?.let(::saved)
                    (saved?.session ?: entity?.let(::decode)) to saved
                }
            }
            // Heartbeats advance the clock only. A journal change can close a route interval.
            if (session != null && raw.isNotEmpty() &&
                (pointsChanged || route.session?.events != session.events || route.session?.endedAt != session.endedAt)) {
                route = withContext(Dispatchers.Default) {
                    val display = CardioMetricsEngine.recordingPoints(session, raw)
                    ensureActive()
                    CardioRecordingRoute(session, saved, display, CardioMetricsEngine.analyzeRoute(session, raw))
                }
            } else if (raw.isEmpty()) route = CardioRecordingRoute(session, saved)
            else route = route.copy(session = session, saved = saved)
            emit(route)
        }
    }

    suspend fun points(uid: String): List<CardioTrackPoint> = withContext(com.ironlog.app.data.objectbox.DatabaseIo) { store.callInReadTx { pointRows(uid).map { it.toDomain() } } }
    suspend fun completed(sinceEpochMs: Long? = null): List<CardioSavedActivity> = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        store.callInReadTx {
            val completed = CardioSessionEntity_.status.equal(CardioStatus.COMPLETED.name)
            val condition = if (sinceEpochMs == null) completed
                else completed.and(CardioSessionEntity_.startedAtEpochMs.greaterOrEqual(sinceEpochMs))
            sessions.query(condition).build().use { it.find() }
                .sortedByDescending { it.startedAtEpochMs }.map { saved(it) }
        }
    }
    suspend fun active(): CardioSession? = withContext(com.ironlog.app.data.objectbox.DatabaseIo) { store.callInReadTx { activeRows().singleOrNull()?.let { decode(it) } } }
    suspend fun getSession(uid: String): CardioSession? = withContext(com.ironlog.app.data.objectbox.DatabaseIo) { store.callInReadTx { row(uid)?.let { decode(it) } } }
    suspend fun activity(uid: String): CardioSavedActivity? = withContext(com.ironlog.app.data.objectbox.DatabaseIo) { store.callInReadTx { row(uid)?.takeIf { it.status == CardioStatus.COMPLETED.name }?.let { saved(it) } } }

    suspend fun updateMetadata(uid: String, title: String, notes: String): Unit = transaction {
        require(title.length <= 120 && notes.length <= 4000) { "Activity text is too long" }
        val entity = row(uid) ?: error("Activity no longer exists")
        check(entity.status == CardioStatus.COMPLETED.name) { "Finish this activity before editing its details" }
        entity.title = title.trim()
        entity.notes = notes.trim()
        sessions.put(entity)
        Unit
    }

    /** Called only when the service cannot establish existing live ownership, never by UI rotation. */
    suspend fun recoverInterrupted(observedAt: CardioClock, uid: String? = null): List<CardioSession> = transaction {
        val candidates = if (uid == null) activeRows() else listOfNotNull(row(uid)?.takeIf { it.status in activeStatuses })
        candidates.map { entity ->
            val state = decode(entity)
            if (state.status in setOf(CardioStatus.RECORDING, CardioStatus.PAUSED, CardioStatus.AUTOPAUSED)) {
                val closing = state.lastDurableCheckpoint ?: state.events.last().clock
                val recovered = applyCommand(entity, CardioCommand(entity.uid, "recovery-${UUID.randomUUID()}", CardioCommandType.INTERRUPT, closing))
                entity.updatedAt = observedAt.timestampEpochMs
                sessions.put(entity)
                recovered
            } else state
        }
    }

    suspend fun delete(uid: String): Unit = transaction {
        tracks.remove(pointRows(uid)); events.remove(eventRows(uid)); row(uid)?.let { sessions.remove(it) }
        Unit
    }

    private fun checkpoint(entity: CardioSessionEntity, clock: CardioClock) {
        entity.checkpointEpochMs = clock.timestampEpochMs; entity.checkpointElapsedRealtimeMs = clock.elapsedRealtimeMs; entity.checkpointBootCount = clock.bootCount
    }
    private fun decode(entity: CardioSessionEntity): CardioSession {
        val journal = eventRows(entity.uid).map { CardioSessionEvent(it.sessionUid, it.commandUid, CardioCommandType.valueOf(it.type), CardioClock(it.timestampEpochMs, it.elapsedRealtimeMs, it.bootCount)) }
        return CardioSession(entity.uid, CardioSport.valueOf(entity.sport), CardioStatus.valueOf(entity.status),
            CardioClock(entity.preparedAtEpochMs, entity.preparedElapsedRealtimeMs, entity.preparedBootCount),
            entity.startedAtEpochMs?.let { CardioClock(it, entity.startedElapsedRealtimeMs!!, entity.startedBootCount) },
            entity.endedAtEpochMs?.let { CardioClock(it, entity.endedElapsedRealtimeMs!!, entity.endedBootCount) },
            entity.checkpointEpochMs?.let { CardioClock(it, entity.checkpointElapsedRealtimeMs!!, entity.checkpointBootCount) },
            entity.segmentIndex, journal, journal.takeLast(128).map { it.commandUid })
    }
    private fun CardioTrackPointEntity.toDomain() = CardioTrackPoint(sessionUid, sequence, segmentIndex,
        CardioRouteSample(latitude, longitude, accuracyMeters, timestampEpochMs, elapsedRealtimeMs, bootCount, altitudeMeters, verticalAccuracyMeters, speedMetersPerSecond, bearingDegrees),
        CardioPointQuality.valueOf(quality), qualityVersion)
    private fun saved(entity: CardioSessionEntity) = CardioSavedActivity(decode(entity),
        CardioMetrics(entity.distanceMeters, entity.elapsedDurationMs, entity.activeDurationMs, entity.movingDurationMs, entity.elevationGainMeters, entity.calculationVersion),
        decodeSplits(entity.kilometerSplitsJson), decodeSplits(entity.mileSplitsJson), entity.title, entity.notes)
    private fun encodeSplits(splits: List<CardioSplit>): String = buildJsonArray {
        splits.forEach { s -> add(buildJsonObject {
            put("index", s.index); put("distanceMeters", s.distanceMeters); put("activeDurationMs", s.activeDurationMs)
            put("elapsedDurationMs", s.elapsedDurationMs); put("complete", s.complete); put("calculationVersion", s.calculationVersion)
        }) }
    }.toString()
    private fun decodeSplits(value: String): List<CardioSplit> = Json.parseToJsonElement(value).jsonArray.map { item ->
        val s = item.jsonObject
        CardioSplit(s.getValue("index").jsonPrimitive.int, s.getValue("distanceMeters").jsonPrimitive.double,
            s.getValue("activeDurationMs").jsonPrimitive.long, s.getValue("elapsedDurationMs").jsonPrimitive.long,
            s.getValue("complete").jsonPrimitive.boolean, s.getValue("calculationVersion").jsonPrimitive.int)
    }
}
