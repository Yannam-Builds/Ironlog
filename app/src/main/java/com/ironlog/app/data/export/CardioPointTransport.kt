package com.ironlog.app.data.export

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** V2 compresses complete V1 point objects as bounded JSON lines. Raw evidence/identities are lossless. */
internal object CardioPointTransport {
    const val MAX_POINTS = 1_000_000
    private const val MAX_COMPRESSED_BYTES = 96 * 1024 * 1024
    private const val MAX_ROW_CHARS = 16 * 1024
    private const val MAX_EXPANDED_CHARS = 1024L * 1024 * 1024
    private const val ENCODING = "gzip-jsonl-v1"

    fun encode(count: Long, emit: ((JSONObject) -> Unit) -> Unit): JSONObject {
        if (count !in 0..MAX_POINTS.toLong()) throw BackupLimitExceededException()
        val output = ByteArrayOutputStream()
        var written = 0L
        var expanded = 0L
        GZIPOutputStream(output).bufferedWriter(Charsets.UTF_8).use { writer ->
            emit { point ->
                if (++written > count) throw BackupLimitExceededException()
                val row = point.toString()
                expanded += row.length + 1L
                if (row.length > MAX_ROW_CHARS || expanded > MAX_EXPANDED_CHARS) throw BackupLimitExceededException()
                writer.write(row); writer.write("\n")
                if (output.size() > MAX_COMPRESSED_BYTES) throw BackupLimitExceededException()
            }
        }
        if (written != count || output.size() > MAX_COMPRESSED_BYTES) throw BackupLimitExceededException()
        return JSONObject().put("encoding", ENCODING).put("count", count)
            .put("data", Base64.getEncoder().encodeToString(output.toByteArray()))
    }

    fun count(value: JSONObject): Int = when (val points = value.get("points")) {
        is JSONArray -> points.length().also {
            require(value.getInt("version") in 1..2 && it <= MAX_POINTS) { "Invalid cardio points array" }
        }
        is JSONObject -> {
            val expected = when (value.getInt("version")) {
                2 -> ENCODING
                3 -> points.getString("encoding").takeIf { it in setOf(CardioBinaryTrackTransport.ENCODING, CardioBinaryTrackTransport.BLOCK_ENCODING) }
                else -> null
            }
            require(expected != null && points.getString("encoding") == expected) { "Unsupported cardio point encoding" }
            val count = points.get("count")
            require(count is Number && count.toLong() in 0..MAX_POINTS.toLong() && count.toDouble() == count.toLong().toDouble()) { "Invalid cardio point count" }
            count.toInt()
        }
        else -> error("Invalid cardio points")
    }

    fun forEach(value: JSONObject, consume: (JSONObject) -> Unit) {
        val expected = count(value)
        when (val points = value.get("points")) {
            is JSONArray -> for (i in 0 until points.length()) consume(points.getJSONObject(i))
            is JSONObject -> {
                val data = points.getString("data")
                require(data.length <= ((MAX_COMPRESSED_BYTES.toLong() + 2) / 3 * 4)) { "Compressed cardio data exceeds import limit" }
                val bytes = openBackupBase64(data, MAX_COMPRESSED_BYTES)
                var rows = 0
                var expanded = 0L
                InputStreamReader(GZIPInputStream(bytes, 8192), Charsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)).buffered().use { reader ->
                    val line = StringBuilder()
                    while (true) {
                        val ch = reader.read()
                        if (ch < 0) { require(line.isEmpty()) { "Truncated cardio point row" }; break }
                        require(++expanded <= MAX_EXPANDED_CHARS) { "Expanded cardio data exceeds import limit" }
                        if (ch == '\n'.code) {
                            require(rows++ < expected && line.isNotEmpty()) { "Cardio point count mismatch" }
                            consume(JSONObject(line.toString())); line.setLength(0)
                        } else {
                            require(line.length < MAX_ROW_CHARS) { "Cardio point row exceeds import limit" }
                            line.append(ch.toChar())
                        }
                    }
                }
                require(rows == expected) { "Cardio point count mismatch" }
            }
        }
    }
}

internal fun openBackupBase64(data: String, maxBytes: Int): InputStream {
    val size = data.indexOfLast { it != '=' } + 1
    val padding = data.length - size
    require(padding <= 2 && size % 4 != 1 &&
        (padding == 0 || data.length % 4 == 0 &&
            (padding == 1 && size % 4 == 3 || padding == 2 && size % 4 == 2)))
    for (index in 0 until size) {
        val character = data[index]
        require(character in 'A'..'Z' || character in 'a'..'z' || character in '0'..'9' ||
            character == '+' || character == '/') { "Invalid cardio encoding" }
    }
    require(size.toLong() * 6 / 8 <= maxBytes)
    val encoded = object : InputStream() {
        private var offset = 0
        override fun available(): Int = data.length - offset
        override fun read(): Int = if (offset == data.length) -1 else data[offset++].code
    }
    return Base64.getDecoder().wrap(encoded)
}
