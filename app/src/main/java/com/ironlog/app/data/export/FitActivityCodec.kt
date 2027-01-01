package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.CardioSessionEntity
import com.ironlog.app.data.objectbox.CardioSessionEventEntity
import com.ironlog.app.data.objectbox.CardioTrackPointEntity
import com.ironlog.app.data.repository.CardioSavedActivity
import com.ironlog.app.data.repository.ImportExportRepository
import com.ironlog.app.data.repository.emptyBackupTrainingData
import com.ironlog.app.domain.cardio.CardioSport
import com.ironlog.app.domain.cardio.CardioTrackPoint
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.DigestInputStream
import java.security.MessageDigest
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * FIT activity interchange. Supports timestamped GPS records for runs, rides and walks.
 * An IronLog archive carries the additional fields and precision needed for exact restoration.
 */
internal object FitActivityCodec {
    private const val FIT_EPOCH = 631065600L
    private const val SEMICIRCLES = 2147483648.0 / 180.0
    private const val MAX_BYTES = 24 * 1024 * 1024
    private const val MAX_RECORDS = 150_000
    private const val UINT32_MAX = 0xffffffffL

    private data class Field(val number: Int, val bytes: Int, val type: Int)
    private data class Definition(
        val message: Int,
        val order: ByteOrder,
        val fields: List<Field>,
        val developerSizes: List<Int> = emptyList(),
    )
    private data class Fix(
        val time: Long,
        val latitude: Double,
        val longitude: Double,
        val altitude: Double?,
        val speed: Double?,
    )
    private data class Timer(val time: Long, val start: Boolean)

    fun toBackup(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val reader = DataInputStream(DigestInputStream(input.buffered(), digest))
        val headerSize = reader.readUnsignedByte()
        require(headerSize in setOf(12, 14)) { "Invalid FIT header" }
        val header = ByteArray(headerSize)
        header[0] = headerSize.toByte()
        reader.readFully(header, 1, headerSize - 1)
        require(String(header, 8, 4, Charsets.US_ASCII) == ".FIT") { "Select a FIT activity file." }
        require((header[1].toInt() and 255) ushr 4 in 1..2) { "Unsupported FIT protocol version" }
        val size = ByteBuffer.wrap(header, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        require(size in 1..MAX_BYTES) { "FIT activity exceeds the supported size." }
        if (headerSize == 14 && (header[12] != 0.toByte() || header[13] != 0.toByte()))
            require(crc(header) == 0) { "FIT header checksum failed" }
        val body = ByteArray(size)
        reader.readFully(body)
        val expectedCrc = reader.readUnsignedByte() or (reader.readUnsignedByte() shl 8)
        require(crc(body, crc(header)) == expectedCrc && reader.read() == -1) { "FIT checksum failed" }
        val uid = "fit-" + digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }

        val buffer = ByteBuffer.wrap(body)
        val definitions = arrayOfNulls<Definition>(16)
        val points = ArrayList<Fix>()
        val timers = ArrayList<Timer>()
        var timestamp: Long? = null
        var summary: Map<Int, Long>? = null
        var fileType: Long? = null
        while (buffer.hasRemaining()) {
            val flags = buffer.u8()
            val compact = (flags and 128) != 0
            val local = if (compact) (flags ushr 5) and 3 else flags and 15
            if (!compact && (flags and 64) != 0) {
                require(buffer.u8() == 0) { "Invalid FIT definition" }
                val architecture = buffer.u8()
                require(architecture in 0..1)
                buffer.order(if (architecture == 0) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
                val global = buffer.short.toInt() and 65535
                val fields = List(buffer.u8()) { Field(buffer.u8(), buffer.u8(), buffer.u8()) }
                val developer = if (flags and 32 != 0) List(buffer.u8()) {
                    buffer.u8()
                    buffer.u8().also { buffer.u8() }
                } else emptyList()
                definitions[local] = Definition(global, buffer.order(), fields, developer)
                continue
            }
            val definition = requireNotNull(definitions[local]) { "Missing FIT message definition" }
            buffer.order(definition.order)
            val values = mutableMapOf<Int, Long>()
            if (compact) {
                val previous = requireNotNull(timestamp) { "FIT compressed timestamp has no reference" }
                val offset = (flags and 31).toLong()
                val next = (previous and 31L.inv()) + offset
                values[253] = if (next < previous) next + 32 else next
            }
            for (field in definition.fields) {
                if (compact && field.number == 253) continue
                val end = buffer.position() + field.bytes
                require(end <= buffer.limit()) { "Truncated FIT field" }
                buffer.number(field)?.let { values[field.number] = it }
                buffer.position(end)
            }
            definition.developerSizes.forEach { buffer.position(buffer.position() + it) }
            values[253]?.let { timestamp = it }
            when (definition.message) {
                0 -> fileType = values[0]
                18 -> {
                    require(summary == null) { "Import single-sport FIT activities one at a time." }
                    summary = values
                }
                20 -> {
                    val lat = values[0]
                    val lon = values[1]
                    if (lat != null && lon != null) {
                        require(points.size < MAX_RECORDS) { "FIT activity has too many GPS records." }
                        val time = requireNotNull(values[253]) { "FIT GPS record is missing its timestamp." }
                        val latitude = lat / SEMICIRCLES
                        val longitude = lon / SEMICIRCLES
                        require(latitude in -90.0..90.0 && longitude in -180.0..180.0)
                        points.add(Fix(time, latitude, longitude,
                            (values[78] ?: values[2])?.let { it / 5.0 - 500.0 },
                            (values[73] ?: values[6])?.let { it / 1000.0 }))
                    }
                }
                21 -> if (values[0] == 0L && values[253] != null) {
                    val time = values.getValue(253)
                    when (values[1]) {
                        0L -> timers.add(Timer(time, true))
                        1L, 4L, 8L, 9L -> timers.add(Timer(time, false))
                    }
                }
            }
        }
        require(fileType == 4L && points.isNotEmpty()) { "This FIT file has no recorded GPS activity." }
        return buildBackup(uid, requireNotNull(summary) { "FIT activity is missing its session summary." }, points, timers)
    }

    private fun buildBackup(uid: String, summary: Map<Int, Long>, points: List<Fix>, timers: List<Timer>): String {
        val sport = when (summary[5]) {
            1L -> CardioSport.RUN
            2L -> CardioSport.BIKE
            11L -> CardioSport.WALK
            else -> error("Choose a recorded FIT run, ride or walk.")
        }
        val first = minOf(summary[2] ?: points.first().time, points.first().time)
        val last = maxOf(summary[253] ?: points.last().time, points.last().time)
        require(first <= last && points.zipWithNext().all { (a, b) -> a.time <= b.time })
        val stopped = timers.filterNot { it.start }.map { it.time }.distinct().sorted()
        var segment = 0
        var distance = 0.0
        var previousFix: Fix? = null
        var priorTime = -1L
        val rows = points.mapIndexed { index, point ->
            val previousSegment = segment
            while (segment < stopped.size && point.time > stopped[segment]) segment++
            val priorFix = previousFix
            if (priorFix != null && previousSegment == segment) {
                val dLat = Math.toRadians(point.latitude - priorFix.latitude)
                val dLon = Math.toRadians(point.longitude - priorFix.longitude)
                val a = kotlin.math.sin(dLat / 2).let { it * it } +
                    kotlin.math.cos(Math.toRadians(point.latitude)) * kotlin.math.cos(Math.toRadians(priorFix.latitude)) *
                    kotlin.math.sin(dLon / 2).let { it * it }
                distance += 12_742_000.0 * kotlin.math.asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
            }
            previousFix = point
            priorTime = maxOf(priorTime + 1, (point.time - first) * 1000)
            CardioTrackPointEntity().apply {
                sessionUid = uid
                sequence = index.toLong()
                identity = "${uid.length}:$uid$index"
                sampleIdentity = identity
                segmentIndex = segment
                timestampEpochMs = toEpochMs(point.time)
                elapsedRealtimeMs = priorTime
                latitude = point.latitude
                longitude = point.longitude
                altitudeMeters = point.altitude
                speedMetersPerSecond = point.speed
                quality = "ACCEPTED"
            }
        }
        val elapsed = maxOf((last - first) * 1000, summary[7] ?: 0, priorTime)
        val active = (summary[8] ?: elapsed).coerceIn(0, elapsed)
        val sourceEvents = mutableListOf(first to "START")
        var recording = true
        timers.sortedBy { it.time }.forEach { event ->
            if (event.time in first..last && event.start != recording) {
                recording = event.start
                sourceEvents.add(event.time to if (recording) "RESUME" else "PAUSE")
            }
        }
        sourceEvents.add(last to "FINISH")
        sourceEvents.add(last to "COMPLETE")
        val events = sourceEvents.mapIndexed { index, (time, type) ->
            CardioSessionEventEntity().apply {
                sessionUid = uid
                commandUid = "fit-$index"
                identity = "${uid.length}:$uid$commandUid"
                orderIndex = index.toLong()
                this.type = type
                timestampEpochMs = toEpochMs(time)
                elapsedRealtimeMs = if (type in setOf("FINISH", "COMPLETE")) elapsed else (time - first) * 1000
            }
        }
        val session = CardioSessionEntity().apply {
            this.uid = uid
            this.sport = sport.name
            status = "COMPLETED"
            preparedAtEpochMs = toEpochMs(first)
            startedAtEpochMs = preparedAtEpochMs
            startedElapsedRealtimeMs = 0
            endedAtEpochMs = toEpochMs(last)
            endedElapsedRealtimeMs = elapsed
            elapsedDurationMs = elapsed
            activeDurationMs = active
            distanceMeters = summary[9]?.div(100.0) ?: distance
            elevationGainMeters = summary[22]?.toDouble()
            segmentIndex = segment
            nextSequence = rows.size.toLong()
            title = "FIT " + sport.displayName.lowercase()
            importSource = "fit"
        }
        return JSONObject().put("type", ImportExportRepository.EXPORT_TYPE)
            .put("version", ImportExportRepository.EXPORT_VERSION)
            .put("data", emptyBackupTrainingData())
            .put("cardio", CardioBackupCodec.encode(listOf(session), rows, events)).toString()
    }

    fun export(activity: CardioSavedActivity, points: List<CardioTrackPoint>, choice: RoutePrivacyChoice): ByteArray {
        val sport = when (activity.session.sport) {
            CardioSport.RUN -> 1
            CardioSport.BIKE -> 2
            CardioSport.WALK -> 11
            else -> error("Only GPS runs, rides and walks can be saved as FIT.")
        }
        val route = when (choice) {
            RoutePrivacyChoice.FULL_ROUTE -> RouteShareRedactor.segments(points)
            RoutePrivacyChoice.ENDPOINT_HIDDEN -> RouteShareRedactor.redact(points).segments
            RoutePrivacyChoice.SUMMARY_ONLY -> emptyList()
        }
        require(route.isNotEmpty()) { "No GPS points remain for this privacy setting." }
        val first = fitTime(route.first().first().sample.timestampEpochMs)
        val last = fitTime(route.last().last().sample.timestampEpochMs)
        val data = ByteArrayOutputStream()
        val unsigned = 0x86
        val signed = 0x85
        val short = 0x84
        val enumType = 0
        data.definition(0, 0, Field(0, 1, enumType), Field(1, 2, short), Field(4, 4, unsigned))
        data.write(0); data.write(4); data.le(255, 2); data.le(first, 4)
        data.definition(1, 20, Field(253, 4, unsigned), Field(0, 4, signed), Field(1, 4, signed),
            Field(78, 4, unsigned), Field(73, 4, unsigned))
        data.definition(2, 21, Field(253, 4, unsigned), Field(0, 1, enumType), Field(1, 1, enumType))
        for (segment in route) {
            data.timer(fitTime(segment.first().sample.timestampEpochMs), true)
            for (point in segment) {
                val fix = point.sample
                data.write(1)
                data.le(fitTime(fix.timestampEpochMs), 4)
                data.le((fix.latitude * SEMICIRCLES).roundToInt().toLong(), 4)
                data.le((fix.longitude * SEMICIRCLES).roundToInt().toLong(), 4)
                data.le(scaled(fix.altitudeMeters?.plus(500), 5.0), 4)
                data.le(scaled(fix.speedMetersPerSecond, 1000.0), 4)
            }
            data.timer(fitTime(segment.last().sample.timestampEpochMs), false)
        }
        val metrics = activity.metrics
        val full = choice == RoutePrivacyChoice.FULL_ROUTE
        val elapsed = if (full) metrics.elapsedDurationMs else (last - first) * 1000
        val active = if (full) metrics.activeDurationMs else route.sumOf { segment ->
            segment.last().sample.timestampEpochMs - segment.first().sample.timestampEpochMs
        }.coerceIn(0, elapsed)
        data.definition(3, 18, Field(253, 4, unsigned), Field(2, 4, unsigned), Field(5, 1, enumType),
            Field(7, 4, unsigned), Field(8, 4, unsigned), Field(9, 4, unsigned))
        data.write(3); data.le(last, 4); data.le(first, 4); data.write(sport)
        data.le(elapsed.coerceIn(0, UINT32_MAX - 1), 4)
        data.le(active.coerceIn(0, UINT32_MAX - 1), 4)
        data.le(scaled(metrics.distanceMeters.takeIf { full }, 100.0), 4)
        data.definition(4, 34, Field(253, 4, unsigned), Field(0, 4, unsigned), Field(1, 2, short),
            Field(2, 1, enumType), Field(3, 1, enumType), Field(4, 1, enumType))
        data.write(4); data.le(last, 4); data.le(active.coerceIn(0, UINT32_MAX - 1), 4)
        data.le(1, 2); data.write(0); data.write(26); data.write(1)
        val file = ByteArrayOutputStream()
        file.write(12); file.write(0x10); file.le(2100, 2); file.le(data.size().toLong(), 4)
        file.write(".FIT".toByteArray(Charsets.US_ASCII))
        data.writeTo(file)
        file.le(crc(file.toByteArray()).toLong(), 2)
        return file.toByteArray()
    }

    private fun ByteBuffer.u8(): Int = get().toInt() and 255
    private fun ByteBuffer.number(field: Field): Long? = when {
        field.type and 31 in setOf(0, 2) && field.bytes == 1 -> u8().takeUnless { it == 255 }?.toLong()
        field.type and 31 == 4 && field.bytes == 2 -> (short.toInt() and 65535).takeUnless { it == 65535 }?.toLong()
        field.type and 31 == 5 && field.bytes == 4 -> int.takeUnless { it == Int.MAX_VALUE }?.toLong()
        field.type and 31 == 6 && field.bytes == 4 -> (int.toLong() and UINT32_MAX).takeUnless { it == UINT32_MAX }
        else -> null
    }

    private fun ByteArrayOutputStream.definition(local: Int, message: Int, vararg fields: Field) {
        write(64 or local); write(0); write(0); le(message.toLong(), 2); write(fields.size)
        fields.forEach { field -> write(field.number); write(field.bytes); write(field.type) }
    }
    private fun ByteArrayOutputStream.timer(time: Long, start: Boolean) {
        write(2); le(time, 4); write(0); write(if (start) 0 else 1)
    }
    private fun ByteArrayOutputStream.le(value: Long, bytes: Int) {
        repeat(bytes) { index -> write((value ushr (8 * index)).toInt() and 255) }
    }
    private fun scaled(value: Double?, scale: Double): Long =
        value?.takeIf { it.isFinite() && it >= 0 }?.times(scale)?.roundToLong()?.coerceAtMost(UINT32_MAX - 1) ?: UINT32_MAX
    private fun fitTime(epochMs: Long): Long = (epochMs / 1000 - FIT_EPOCH).also { require(it in 0 until UINT32_MAX) }
    private fun toEpochMs(fit: Long): Long = (fit + FIT_EPOCH) * 1000
    private fun crc(bytes: ByteArray, seed: Int = 0): Int {
        var value = seed
        for (byte in bytes) {
            value = value xor (byte.toInt() and 255)
            repeat(8) { value = if (value and 1 != 0) (value ushr 1) xor 0xa001 else value ushr 1 }
        }
        return value
    }
}
