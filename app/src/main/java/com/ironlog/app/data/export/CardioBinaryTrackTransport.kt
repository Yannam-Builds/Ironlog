package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.CardioTrackPointEntity
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONObject

/** V3 route records retain IEEE 754 bits and nullable sensor values. Coordinates are never rounded. */
internal object CardioBinaryTrackTransport {
    const val BLOCK_ENCODING = "gzip-track-session-blocks-v1"
    const val ENCODING = "gzip-track-binary-v1"
    private const val MAGIC = 0x49524C31
    private const val MAX_BYTES = 96 * 1024 * 1024
    private const val MAX_TEXT = 16 * 1024
    private const val MAX_EXPANDED = 1024L * 1024 * 1024

    fun signature(count: Long, read: ((CardioTrackPointEntity) -> Unit) -> Unit): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val sink = object : java.io.OutputStream() {
            override fun write(value: Int) { digest.update(value.toByte()) }
            override fun write(values: ByteArray, offset: Int, length: Int) { digest.update(values, offset, length) }
        }
        val budget = BackupByteCounter(MAX_EXPANDED)
        val stream = DataOutputStream(sink)
        stream.writeInt(MAGIC)
        stream.writeLong(count)
        read { writeRow(stream, it, budget) }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    fun encode(count: Long, read: ((CardioTrackPointEntity) -> Unit) -> Unit): JSONObject {
        if (count !in 0..CardioPointTransport.MAX_POINTS.toLong()) throw BackupLimitExceededException()
        val compressed = ByteArrayOutputStream()
        val expanded = BackupByteCounter(MAX_EXPANDED)
        var emitted = 0L
        DataOutputStream(GZIPOutputStream(compressed, 8192).buffered()).use { stream ->
            stream.writeInt(MAGIC)
            stream.writeInt(count.toInt())
            read { row ->
                if (++emitted > count || compressed.size() > MAX_BYTES) throw BackupLimitExceededException()
                writeRow(stream, row, expanded)
            }
        }
        check(emitted == count) { "Cardio point count changed during export." }
        if (compressed.size() > MAX_BYTES) throw BackupLimitExceededException()
        return JSONObject().put("encoding", ENCODING).put("count", count)
            .put("data", Base64.getEncoder().encodeToString(compressed.toByteArray()))
    }

    fun readBlocks(section: JSONObject, expected: Int, consume: (CardioTrackPointEntity) -> Unit) {
        if (section.getString("encoding") == ENCODING) {
            read(section, expected, consume)
            return
        }
        require(section.getString("encoding") == BLOCK_ENCODING)
        val blocks = section.getJSONArray("blocks")
        require(blocks.length() <= 10_000)
        val seen = HashSet<String>()
        var total = 0L
        for (index in 0 until blocks.length()) {
            val block = blocks.getJSONObject(index)
            val uid = block.getString("sessionUid")
            require(uid.isNotBlank() && seen.add(uid)) { "Duplicate binary route block" }
            require(block.getString("encoding") == ENCODING)
            val count = block.getInt("count")
            require(count in 1..CardioPointTransport.MAX_POINTS)
            total += count
            require(total <= expected) { "GPS point count exceeds manifest" }
            read(block, count) { point ->
                require(point.sessionUid == uid) { "GPS point belongs to a different activity" }
                consume(point)
            }
        }
        require(total == expected.toLong()) { "GPS point count differs from manifest" }
    }

    private fun read(block: JSONObject, expected: Int, consume: (CardioTrackPointEntity) -> Unit) {
        val compressed = openBackupBase64(block.getString("data"), MAX_BYTES)
        val expanded = BackupByteCounter(MAX_EXPANDED)
        DataInputStream(GZIPInputStream(compressed, 8192).buffered()).use { stream ->
            require(stream.readInt() == MAGIC && stream.readInt() == expected) { "Invalid binary route header" }
            repeat(expected) { consume(readRow(stream, expanded)) }
            require(stream.read() == -1) { "Unexpected data after the final GPS point" }
        }
    }

    private fun writeRow(stream: DataOutputStream, row: CardioTrackPointEntity, budget: BackupByteCounter) {
        budget.add(93)
        listOf(row.identity, row.sampleIdentity, row.sessionUid, row.quality).forEach { text ->
            val bytes = text.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_TEXT) throw BackupLimitExceededException()
            budget.add(bytes.size)
            stream.writeInt(bytes.size)
            stream.write(bytes)
        }
        stream.writeLong(row.sequence)
        stream.writeInt(row.segmentIndex)
        stream.writeLong(row.timestampEpochMs)
        stream.writeLong(row.elapsedRealtimeMs)
        stream.writeInt(row.bootCount)
        stream.writeInt(row.qualityVersion)
        stream.writeLong(row.latitude.toRawBits())
        stream.writeLong(row.longitude.toRawBits())
        stream.writeLong(row.accuracyMeters.toRawBits())
        val sensors = listOf(row.altitudeMeters, row.verticalAccuracyMeters, row.speedMetersPerSecond, row.bearingDegrees)
        var flags = 0
        sensors.forEachIndexed { index, value -> if (value != null) flags = flags or (1 shl index) }
        stream.writeByte(flags)
        sensors.forEach { value ->
            if (value != null) {
                budget.add(8)
                stream.writeLong(value.toRawBits())
            }
        }
    }

    private fun readRow(stream: DataInputStream, budget: BackupByteCounter): CardioTrackPointEntity {
        budget.add(93)
        fun text(): String {
            val size = stream.readInt()
            require(size in 0..MAX_TEXT) { "Invalid binary route text length" }
            budget.add(size)
            val bytes = ByteArray(size)
            stream.readFully(bytes)
            return Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }
        return CardioTrackPointEntity().apply {
            identity = text()
            sampleIdentity = text()
            sessionUid = text()
            quality = text()
            sequence = stream.readLong()
            segmentIndex = stream.readInt()
            timestampEpochMs = stream.readLong()
            elapsedRealtimeMs = stream.readLong()
            bootCount = stream.readInt()
            qualityVersion = stream.readInt()
            latitude = Double.fromBits(stream.readLong())
            longitude = Double.fromBits(stream.readLong())
            accuracyMeters = Double.fromBits(stream.readLong())
            val flags = stream.readUnsignedByte()
            require(flags < 16) { "Unknown sensor flags in binary route" }
            fun sensor(index: Int): Double? {
                if ((flags and (1 shl index)) == 0) return null
                budget.add(8)
                return Double.fromBits(stream.readLong())
            }
            altitudeMeters = sensor(0)
            verticalAccuracyMeters = sensor(1)
            speedMetersPerSecond = sensor(2)
            bearingDegrees = sensor(3)
        }
    }
}

private class BackupByteCounter(private val limit: Long) {
    private var consumed = 0L
    fun add(bytes: Int) {
        consumed += bytes.toLong()
        if (consumed > limit) throw BackupLimitExceededException()
    }
}
