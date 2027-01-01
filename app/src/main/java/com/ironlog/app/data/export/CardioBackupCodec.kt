package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.domain.cardio.*
import io.objectbox.BoxStore
import io.objectbox.query.QueryBuilder
import org.json.JSONArray
import org.json.JSONObject

data class CardioBackupRows(val sessions: List<CardioSessionEntity>, val points: List<CardioTrackPointEntity>, val events: List<CardioSessionEventEntity>)

/** Versioned private backup: route coordinates are retained; this is never a public share payload. */
object CardioBackupCodec {
    private const val COMPRESSED_THRESHOLD = 1000
    private fun header(sessions: List<CardioSessionEntity>, events: List<CardioSessionEventEntity>, version: Int): JSONObject {
        if (sessions.size > 10000 || events.size > 100000) throw BackupLimitExceededException()
        return JSONObject().put("version", version).put("sessions", JSONArray(sessions.map(::encodeSession)))
            .put("events", JSONArray(events.map(::encodeEvent)))
    }
    fun encode(sessions: List<CardioSessionEntity>, points: List<CardioTrackPointEntity>, events: List<CardioSessionEventEntity>): JSONObject {
        if (points.size > CardioPointTransport.MAX_POINTS) throw BackupLimitExceededException()
        val heap = BackupPointHeapBudget()
        points.forEach { heap.add(it.identity, it.sampleIdentity, it.sessionUid, it.quality) }
        val compressed = points.size >= COMPRESSED_THRESHOLD
        return header(sessions, events, if (compressed) 2 else 1).put("points",
            if (compressed) CardioPointTransport.encode(points.size.toLong()) { emit -> points.forEach { emit(encodePoint(it)) } }
            else JSONArray(points.map(::encodePoint))).also { requireBackupJsonFits(it) }
    }
    fun export(store: BoxStore, binaryRoutes: Boolean = true, routeCache: java.io.File? = null): JSONObject {
        val box = store.boxFor(CardioTrackPointEntity::class.java)
        val count = box.count()
        if (count > CardioPointTransport.MAX_POINTS) throw BackupLimitExceededException()
        if (count < COMPRESSED_THRESHOLD) return encode(store.boxFor(CardioSessionEntity::class.java).all,
            box.all, store.boxFor(CardioSessionEventEntity::class.java).all)
        val sessions = store.boxFor(CardioSessionEntity::class.java).all
        val events = store.boxFor(CardioSessionEventEntity::class.java).all
        if (binaryRoutes) {
            val blocks = JSONArray()
            var exported = 0L
            val cache = routeCache?.let(::CardioBackupBlockCache)
            val condition = CardioTrackPointEntity_.sessionUid.equal("", QueryBuilder.StringOrder.CASE_SENSITIVE)
            box.query(condition).order(CardioTrackPointEntity_.objectBoxId).build().use { query ->
                sessions.forEach { session ->
                    query.setParameter(CardioTrackPointEntity_.sessionUid, session.uid)
                    val routeCount = query.count()
                    if (routeCount == 0L) return@forEach
                    exported += routeCount
                    val block = cache?.encode(session, routeCount) { consume ->
                        query.forEach { consume(it) }
                    } ?: CardioBinaryTrackTransport.encode(routeCount) { consume ->
                        query.forEach { consume(it) }
                    }
                    blocks.put(block.put("sessionUid", session.uid))
                }
            }
            check(exported == count) { "A GPS point references an activity missing from backup." }
            cache?.prune()
            return header(sessions, events, 3).put("points", JSONObject()
                .put("encoding", CardioBinaryTrackTransport.BLOCK_ENCODING)
                .put("count", count)
                .put("blocks", blocks)
            ).also { requireBackupJsonFits(it) }
        }
        return header(sessions, events, 2).put("points",
            CardioPointTransport.encode(count) { emit ->
                forEachStoredPoint(store) { emit(encodePoint(it)) }
            })
            .also { requireBackupJsonFits(it) }
    }
    /** Traverse IDs once and load rows lazily. Caller owns a read/write transaction. */
    internal fun forEachStoredPoint(store: BoxStore, consume: (CardioTrackPointEntity) -> Unit) {
        store.boxFor(CardioTrackPointEntity::class.java).query()
            .order(CardioTrackPointEntity_.objectBoxId).build().use { query ->
                query.forEach { point -> consume(point) }
            }
    }
    internal fun updateStoredPointDigest(store: BoxStore, digest: java.security.MessageDigest) {
        forEachStoredPoint(store) { point ->
            digest.update(encodePoint(point).toString().toByteArray(Charsets.UTF_8)); digest.update(10.toByte())
        }
    }
    fun clear(store: BoxStore) {
        store.boxFor(CardioTrackPointEntity::class.java).removeAll()
        store.boxFor(CardioSessionEventEntity::class.java).removeAll()
        store.boxFor(CardioSessionEntity::class.java).removeAll()
    }
    fun decode(value: JSONObject?): CardioBackupRows = decode(value, null) {}

    internal fun decode(
        value: JSONObject?,
        stage: CardioPointStage?,
        checkCancelled: () -> Unit,
    ): CardioBackupRows {
        if (value == null) return CardioBackupRows(emptyList(), emptyList(), emptyList())
        requireBackupJsonFits(value)
        require(value.getInt("version") in 1..3) { "Unsupported cardio backup version" }
        fun rows(key: String, limit: Int): List<JSONObject> {
            val array = value.getJSONArray(key)
            require(array.length() <= limit) { "Cardio $key exceeds import limit" }
            return (0 until array.length()).map { array.getJSONObject(it) }
        }
        fun forEachPoint(consume: (CardioTrackPointEntity) -> Unit) {
            if (value.getInt("version") == 3) {
                CardioBinaryTrackTransport.readBlocks(value.getJSONObject("points"), pointCount(value), consume)
            } else CardioPointTransport.forEach(value) { consume(decodePoint(it)) }
        }
        val sessions = rows("sessions", 10000).map(::decodeSession)
        val points = if (stage == null) {
            val heap = BackupPointHeapBudget()
            ArrayList<CardioTrackPointEntity>().apply {
                forEachPoint { point ->
                    heap.add(point.identity, point.sampleIdentity, point.sessionUid, point.quality)
                    add(point)
                }
            }
        } else emptyList()
        val events = rows("events", 100000).map(::decodeEvent)
        require(sessions.map { it.uid }.toSet().size == sessions.size) { "Duplicate cardio session" }
        val ids = sessions.map { it.uid }.toSet()
        sessions.forEach(::validateSession)
        requireSingleOwner(sessions)
        if (stage == null) require(points.map { it.identity }.toSet().size == points.size && points.map { it.sampleIdentity }.toSet().size == points.size)
        require(events.map { it.identity }.toSet().size == events.size)
        val bootIds = linkedSetOf<Int>()
        sessions.forEach { s ->
            bootIds.add(s.preparedBootCount)
            bootIds.add(s.startedBootCount)
            bootIds.add(s.endedBootCount)
            bootIds.add(s.checkpointBootCount)
        }
        if (stage != null) {
            stage.load { emit ->
                forEachPoint { point ->
                    checkCancelled()
                    validatePoint(point, ids)
                    bootIds.add(point.bootCount)
                    emit(point)
                }
            }
        } else points.forEach {
            validatePoint(it, ids)
            bootIds.add(it.bootCount)
        }
        val sessionsByUid = sessions.associateBy { it.uid }
        var previous: CardioTrackPointEntity? = null
        var acceptedInSegment: CardioTrackPointEntity? = null
        fun validateSequence(point: CardioTrackPointEntity) {
            checkCancelled()
            require(point.sequence < sessionsByUid.getValue(point.sessionUid).nextSequence)
            val old = previous?.takeIf { it.sessionUid == point.sessionUid }
            require(old == null || point.segmentIndex >= old.segmentIndex)
            if (old == null || old.segmentIndex != point.segmentIndex) acceptedInSegment = null
            if (point.quality == "ACCEPTED") {
                acceptedInSegment?.let { require(point.bootCount == it.bootCount && point.elapsedRealtimeMs > it.elapsedRealtimeMs) }
                acceptedInSegment = point
            }
            previous = point
        }
        if (stage != null) stage.forEachInRouteOrder(ids, ::validateSequence)
        else points.sortedWith(compareBy<CardioTrackPointEntity> { it.sessionUid }.thenBy { it.sequence })
            .forEach(::validateSequence)
        events.forEach { e ->
            require(e.sessionUid in ids && e.commandUid.isNotBlank() && e.orderIndex >= 0 && e.timestampEpochMs >= 0 && e.elapsedRealtimeMs >= 0)
            require(e.type in CardioCommandType.entries.map { it.name } && e.identity == "${e.sessionUid.length}:${e.sessionUid}${e.commandUid}")
        }
        events.groupBy { it.sessionUid }.values.forEach { journal ->
            require(journal.sortedBy { it.orderIndex }.map { it.orderIndex } == journal.indices.map { it.toLong() })
        }
        // Imported monotonic evidence remains mutually comparable, but never matches a local boot.
        events.forEach { bootIds.add(it.bootCount) }
        val foreignBoot = bootIds.withIndex().associate { it.value to -(it.index + 1) }
        if (stage != null) stage.bootNumbers = foreignBoot
        points.forEach { it.bootCount = foreignBoot.getValue(it.bootCount) }
        events.forEach { it.bootCount = foreignBoot.getValue(it.bootCount) }
        val eventsMutable = mutableListOf<CardioSessionEventEntity>()
        sessions.forEach { s ->
            s.preparedBootCount = foreignBoot.getValue(s.preparedBootCount)
            s.startedBootCount = foreignBoot.getValue(s.startedBootCount)
            s.endedBootCount = foreignBoot.getValue(s.endedBootCount)
            s.checkpointBootCount = foreignBoot.getValue(s.checkpointBootCount)
            s.imported = true
            if (s.status in setOf("RECORDING", "PAUSED", "AUTOPAUSED", "INTERRUPTED")) {
                s.status = "INTERRUPTED"; s.gapPending = true
                val journal = events.filter { it.sessionUid == s.uid }
                val last = journal.maxByOrNull { it.orderIndex }
                if (last?.type in setOf("START", "RESUME", "AUTO_RESUME", "AUTO_PAUSE", "PAUSE")) {
                    // Close at the last durable checkpoint, excluding unobserved foreign downtime.
                    val clock = s.checkpointEpochMs ?: last!!.timestampEpochMs
                    val mono = s.checkpointElapsedRealtimeMs ?: last!!.elapsedRealtimeMs
                    val boot = if (s.checkpointEpochMs != null) s.checkpointBootCount else last!!.bootCount
                    var command = "backup-interrupted-${journal.size}"
                    while (journal.any { it.commandUid == command }) command += "-recovered"
                    eventsMutable.add(CardioSessionEventEntity().apply {
                        sessionUid = s.uid; commandUid = command; identity = "${s.uid.length}:${s.uid}$command"
                        orderIndex = journal.size.toLong(); type = "INTERRUPT"; timestampEpochMs = clock; elapsedRealtimeMs = mono; bootCount = boot
                    })
                }
            }
        }
        return CardioBackupRows(sessions, points, events + eventsMutable)
    }

    /** Caller owns the existing restore transaction. Any identity collision rejects the entire import. */
    fun import(store: BoxStore, value: JSONObject?) {
        importRows(store, decode(value))
    }
    internal fun importRows(
        store: BoxStore,
        rows: CardioBackupRows,
        stage: CardioPointStage? = null,
        keepExisting: Boolean = false,
        checkCancelled: () -> Unit = {},
    ) {
        val existingSessions = store.boxFor(CardioSessionEntity::class.java).all
        val existing = existingSessions.mapTo(HashSet()) { it.uid }
        val conflicts = rows.sessions.map { it.uid }.filterTo(HashSet()) { it in existing }
        require(keepExisting || conflicts.isEmpty()) {
            "Cardio session already exists. Choose Keep existing cardio to skip matching IDs."
        }
        val incoming = rows.sessions.filterNot { it.uid in conflicts }
        requireSingleOwner(existingSessions + incoming)
        store.boxFor(CardioSessionEntity::class.java).put(incoming)
        val points = store.boxFor(CardioTrackPointEntity::class.java)
        if (stage == null) points.put(rows.points.filterNot { it.sessionUid in conflicts })
        else stage.copyTo(points, conflicts, checkCancelled)
        store.boxFor(CardioSessionEventEntity::class.java).put(rows.events.filterNot { it.sessionUid in conflicts })
    }
    private fun validateSession(s: CardioSessionEntity) {
            require(s.uid.isNotBlank() && s.uid.length <= 256 && s.title.length <= 4096 && s.notes.length <= 65536)
            require(s.sport in CardioSport.entries.map { it.name } && s.status in CardioStatus.entries.map { it.name })
            require(s.calculationVersion in 1..2 && s.segmentIndex >= 0 && s.nextSequence >= 0)
            require(s.distanceMeters.isFinite() && s.distanceMeters >= 0 && s.elapsedDurationMs >= 0 && s.activeDurationMs in 0..s.elapsedDurationMs)
            require(s.movingDurationMs == null || s.movingDurationMs!! in 0..s.activeDurationMs)
            require(s.elevationGainMeters == null || s.elevationGainMeters!!.isFinite() && s.elevationGainMeters!! >= 0)
            require(s.preparedAtEpochMs >= 0 && s.preparedElapsedRealtimeMs >= 0)
            listOf(s.startedAtEpochMs to s.startedElapsedRealtimeMs, s.endedAtEpochMs to s.endedElapsedRealtimeMs, s.checkpointEpochMs to s.checkpointElapsedRealtimeMs).forEach { (wall, mono) ->
                require((wall == null) == (mono == null) && (wall == null || wall >= 0 && mono!! >= 0))
            }
            require(s.startedElapsedRealtimeMs == null || s.endedElapsedRealtimeMs == null ||
                s.startedBootCount != s.endedBootCount || s.endedElapsedRealtimeMs!! >= s.startedElapsedRealtimeMs!!)
            listOf(s.kilometerSplitsJson, s.mileSplitsJson).forEach { encoded ->
                val splits = JSONArray(encoded); require(splits.length() <= 10000)
                for (i in 0 until splits.length()) {
                    val split = splits.getJSONObject(i)
                    require(split.getInt("calculationVersion") in 1..2 && split.getInt("index") == i + 1)
                    require(split.getDouble("distanceMeters").isFinite() && split.getDouble("distanceMeters") >= 0)
                    require(split.getLong("activeDurationMs") >= 0 && split.getLong("elapsedDurationMs") >= split.getLong("activeDurationMs"))
                    split.getBoolean("complete")
                }
            }
        }

    private fun validatePoint(p: CardioTrackPointEntity, ids: Set<String>) {
            require(p.sessionUid in ids && p.sequence >= 0 && p.segmentIndex >= 0 && p.timestampEpochMs >= 0 && p.elapsedRealtimeMs >= 0)
            require(p.identity == "${p.sessionUid.length}:${p.sessionUid}${p.sequence}" && p.sampleIdentity.isNotBlank())
            require(p.quality in CardioPointQuality.entries.map { it.name } && p.qualityVersion == 1)
            if (p.quality == "ACCEPTED") {
                require(p.latitude.isFinite() && p.longitude.isFinite() && p.latitude in -90.0..90.0 && p.longitude in -180.0..180.0)
                require(p.accuracyMeters.isFinite() && p.accuracyMeters >= 0)
                require(listOfNotNull(p.altitudeMeters, p.verticalAccuracyMeters, p.speedMetersPerSecond, p.bearingDegrees).all { it.isFinite() })
            }
        }

    internal fun pointCount(value: JSONObject?): Int = if (value == null) 0 else CardioPointTransport.count(value)
    internal fun localMetadata(store: BoxStore): JSONObject = JSONObject().put("version", 1)
        .put("sessions", JSONArray(store.boxFor(CardioSessionEntity::class.java).all.map(::encodeSession)))
        .put("points", JSONArray()).put("events", JSONArray(store.boxFor(CardioSessionEventEntity::class.java).all.map(::encodeEvent)))

    /** Validate trusted indexed rows directly, without JSON reconstruction or foreign-clock normalization. */
    internal fun validateLocal(store: BoxStore) {
        val sessions = store.boxFor(CardioSessionEntity::class.java).all
        sessions.forEach(::validateSession); requireSingleOwner(sessions)
        val byUid = sessions.associateBy { it.uid }
        val ids = byUid.keys
        // Database unique indexes protect identities. Source transactions and import validation
        // own ordering; this trusted path checks references and values without copying/sorting history.
        forEachStoredPoint(store) { point ->
            validatePoint(point, ids)
            require(point.sequence < byUid.getValue(point.sessionUid).nextSequence)
        }
        store.boxFor(CardioSessionEventEntity::class.java).all.groupBy { it.sessionUid }.forEach { (uid, journal) ->
            require(uid in ids)
            journal.sortedBy { it.orderIndex }.forEachIndexed { index, event ->
                require(event.orderIndex == index.toLong() && event.commandUid.isNotBlank())
                require(event.identity == "${event.sessionUid.length}:${event.sessionUid}${event.commandUid}")
                require(event.type in CardioCommandType.entries.map { it.name } && event.timestampEpochMs >= 0 && event.elapsedRealtimeMs >= 0)
            }
        }
    }
    /** Interrupted/preparing/finalizing sessions still own resumable work, even without a service. */
    fun requireSingleOwner(sessions: List<CardioSessionEntity>) {
        require(sessions.count { it.status !in setOf("COMPLETED", "DISCARDED") } <= 1) {
            "Only one unfinished cardio activity can be retained. Finish or discard the existing activity before importing another."
        }
    }
    private fun long(o: JSONObject, key: String): Long {
        val value = o.get(key)
        require(value is Number) { "Cardio $key must be an integer" }
        return try { java.math.BigDecimal(value.toString()).longValueExact() }
        catch (failure: ArithmeticException) { throw IllegalArgumentException("Cardio $key must be an integer", failure) }
    }
    private fun int(o: JSONObject, key: String): Int {
        val value = long(o, key)
        require(value in Int.MIN_VALUE..Int.MAX_VALUE)
        return value.toInt()
    }
    private fun boolean(o: JSONObject, key: String): Boolean = (o.get(key) as? Boolean)
        ?: throw IllegalArgumentException("Cardio $key must be boolean")
    private fun string(o: JSONObject, key: String): String = (o.get(key) as? String)
        ?: throw IllegalArgumentException("Cardio $key must be text")
    private fun number(o: JSONObject, key: String, value: Double?) {
        if (value == null || value.isFinite()) o.put(key, value ?: JSONObject.NULL)
        else {
            o.put(key, JSONObject.NULL)
            val metadata = o.optJSONObject("nonFinite") ?: JSONObject().also { o.put("nonFinite", it) }
            metadata.put(key, when { value.isNaN() -> "NaN"; value > 0 -> "Infinity"; else -> "-Infinity" })
        }
    }
    private fun double(o: JSONObject, key: String, nullable: Boolean): Double? {
        if (!o.isNull(key)) {
            require(o.get(key) is Number) { "Cardio $key must be numeric" }
            return o.getDouble(key).also { require(it.isFinite()) }
        }
        return when (o.optJSONObject("nonFinite")?.optString(key)) {
            "NaN" -> Double.NaN; "Infinity" -> Double.POSITIVE_INFINITY; "-Infinity" -> Double.NEGATIVE_INFINITY
            null, "" -> { require(nullable) { "Missing cardio number $key" }; null }
            else -> error("Invalid nonfinite cardio metadata")
        }
    }
    private fun encodeSession(v: CardioSessionEntity): JSONObject = JSONObject().also { o ->
        o.put("uid", v.uid)
        o.put("sport", v.sport)
        o.put("status", v.status)
        o.put("preparedAtEpochMs", v.preparedAtEpochMs)
        o.put("preparedElapsedRealtimeMs", v.preparedElapsedRealtimeMs)
        o.put("preparedBootCount", v.preparedBootCount)
        o.put("startedAtEpochMs", v.startedAtEpochMs ?: JSONObject.NULL)
        o.put("startedElapsedRealtimeMs", v.startedElapsedRealtimeMs ?: JSONObject.NULL)
        o.put("startedBootCount", v.startedBootCount)
        o.put("endedAtEpochMs", v.endedAtEpochMs ?: JSONObject.NULL)
        o.put("endedElapsedRealtimeMs", v.endedElapsedRealtimeMs ?: JSONObject.NULL)
        o.put("endedBootCount", v.endedBootCount)
        o.put("checkpointEpochMs", v.checkpointEpochMs ?: JSONObject.NULL)
        o.put("checkpointElapsedRealtimeMs", v.checkpointElapsedRealtimeMs ?: JSONObject.NULL)
        o.put("checkpointBootCount", v.checkpointBootCount)
        o.put("segmentIndex", v.segmentIndex)
        o.put("nextSequence", v.nextSequence)
        o.put("gapPending", v.gapPending)
        number(o, "distanceMeters", v.distanceMeters)
        o.put("elapsedDurationMs", v.elapsedDurationMs)
        o.put("activeDurationMs", v.activeDurationMs)
        o.put("movingDurationMs", v.movingDurationMs ?: JSONObject.NULL)
        number(o, "elevationGainMeters", v.elevationGainMeters)
        o.put("calculationVersion", v.calculationVersion)
        o.put("kilometerSplitsJson", v.kilometerSplitsJson)
        o.put("mileSplitsJson", v.mileSplitsJson)
        o.put("title", v.title)
        o.put("notes", v.notes)
        o.put("imported", v.imported)
        o.put("importSource", v.importSource)
        o.put("importBatchId", v.importBatchId)
        o.put("createdAt", v.createdAt)
        o.put("updatedAt", v.updatedAt)
    }
    private fun decodeSession(o: JSONObject): CardioSessionEntity = CardioSessionEntity().apply {
        uid = string(o, "uid")
        sport = string(o, "sport")
        status = string(o, "status")
        preparedAtEpochMs = long(o, "preparedAtEpochMs")
        preparedElapsedRealtimeMs = long(o, "preparedElapsedRealtimeMs")
        preparedBootCount = int(o, "preparedBootCount")
        startedAtEpochMs = if (o.isNull("startedAtEpochMs")) null else long(o, "startedAtEpochMs")
        startedElapsedRealtimeMs = if (o.isNull("startedElapsedRealtimeMs")) null else long(o, "startedElapsedRealtimeMs")
        startedBootCount = int(o, "startedBootCount")
        endedAtEpochMs = if (o.isNull("endedAtEpochMs")) null else long(o, "endedAtEpochMs")
        endedElapsedRealtimeMs = if (o.isNull("endedElapsedRealtimeMs")) null else long(o, "endedElapsedRealtimeMs")
        endedBootCount = int(o, "endedBootCount")
        checkpointEpochMs = if (o.isNull("checkpointEpochMs")) null else long(o, "checkpointEpochMs")
        checkpointElapsedRealtimeMs = if (o.isNull("checkpointElapsedRealtimeMs")) null else long(o, "checkpointElapsedRealtimeMs")
        checkpointBootCount = int(o, "checkpointBootCount")
        segmentIndex = int(o, "segmentIndex")
        nextSequence = long(o, "nextSequence")
        gapPending = boolean(o, "gapPending")
        distanceMeters = double(o, "distanceMeters", false)!!
        elapsedDurationMs = long(o, "elapsedDurationMs")
        activeDurationMs = long(o, "activeDurationMs")
        movingDurationMs = if (o.isNull("movingDurationMs")) null else long(o, "movingDurationMs")
        elevationGainMeters = double(o, "elevationGainMeters", true)
        calculationVersion = int(o, "calculationVersion")
        kilometerSplitsJson = string(o, "kilometerSplitsJson")
        mileSplitsJson = string(o, "mileSplitsJson")
        title = string(o, "title")
        notes = string(o, "notes")
        imported = boolean(o, "imported")
        importSource = string(o, "importSource")
        importBatchId = string(o, "importBatchId")
        createdAt = long(o, "createdAt")
        updatedAt = long(o, "updatedAt")
    }
    private fun encodePoint(v: CardioTrackPointEntity): JSONObject = JSONObject().also { o ->
        o.put("identity", v.identity)
        o.put("sampleIdentity", v.sampleIdentity)
        o.put("sessionUid", v.sessionUid)
        o.put("sequence", v.sequence)
        o.put("segmentIndex", v.segmentIndex)
        o.put("timestampEpochMs", v.timestampEpochMs)
        o.put("elapsedRealtimeMs", v.elapsedRealtimeMs)
        o.put("bootCount", v.bootCount)
        number(o, "latitude", v.latitude)
        number(o, "longitude", v.longitude)
        number(o, "accuracyMeters", v.accuracyMeters)
        number(o, "altitudeMeters", v.altitudeMeters)
        number(o, "verticalAccuracyMeters", v.verticalAccuracyMeters)
        number(o, "speedMetersPerSecond", v.speedMetersPerSecond)
        number(o, "bearingDegrees", v.bearingDegrees)
        o.put("quality", v.quality)
        o.put("qualityVersion", v.qualityVersion)
    }
    private fun decodePoint(o: JSONObject): CardioTrackPointEntity = CardioTrackPointEntity().apply {
        identity = string(o, "identity")
        sampleIdentity = string(o, "sampleIdentity")
        sessionUid = string(o, "sessionUid")
        sequence = long(o, "sequence")
        segmentIndex = int(o, "segmentIndex")
        timestampEpochMs = long(o, "timestampEpochMs")
        elapsedRealtimeMs = long(o, "elapsedRealtimeMs")
        bootCount = int(o, "bootCount")
        latitude = double(o, "latitude", false)!!
        longitude = double(o, "longitude", false)!!
        accuracyMeters = double(o, "accuracyMeters", false)!!
        altitudeMeters = double(o, "altitudeMeters", true)
        verticalAccuracyMeters = double(o, "verticalAccuracyMeters", true)
        speedMetersPerSecond = double(o, "speedMetersPerSecond", true)
        bearingDegrees = double(o, "bearingDegrees", true)
        quality = string(o, "quality")
        qualityVersion = int(o, "qualityVersion")
    }
    private fun encodeEvent(v: CardioSessionEventEntity): JSONObject = JSONObject().also { o ->
        o.put("identity", v.identity)
        o.put("sessionUid", v.sessionUid)
        o.put("commandUid", v.commandUid)
        o.put("orderIndex", v.orderIndex)
        o.put("type", v.type)
        o.put("timestampEpochMs", v.timestampEpochMs)
        o.put("elapsedRealtimeMs", v.elapsedRealtimeMs)
        o.put("bootCount", v.bootCount)
    }
    private fun decodeEvent(o: JSONObject): CardioSessionEventEntity = CardioSessionEventEntity().apply {
        identity = string(o, "identity")
        sessionUid = string(o, "sessionUid")
        commandUid = string(o, "commandUid")
        orderIndex = long(o, "orderIndex")
        type = string(o, "type")
        timestampEpochMs = long(o, "timestampEpochMs")
        elapsedRealtimeMs = long(o, "elapsedRealtimeMs")
        bootCount = int(o, "bootCount")
    }
}
