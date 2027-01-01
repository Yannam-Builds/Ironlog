package com.ironlog.app.data.export

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Standalone V3 file. Ordinal entry names keep user-provided activity IDs out of archive paths. */
internal object BackupArchive {
    private const val MANIFEST = "manifest.json"
    private const val TRAINING = "training.json"
    private const val ARCHIVE_VERSION = "ironlog_backup_archive"

    fun write(payload: JSONObject, output: OutputStream) {
        val archiveHeader = payload.without("data")
        val blocks = binaryBlocks(payload)
        if (blocks != null) {
            val original = payload.getJSONObject("cardio")
            val cardio = original.without("points")
            val transport = original.getJSONObject("points").without("blocks")
            transport.put("blocks", JSONArray().apply {
                for (index in 0 until blocks.length()) put(blocks.getJSONObject(index).without("data"))
            })
            cardio.put("points", transport)
            archiveHeader.put("cardio", cardio)
        }
        ZipOutputStream(output.buffered()).use { zip ->
            zip.entry(MANIFEST) {
                write(JSONObject().put("format", ARCHIVE_VERSION).put("version", 3)
                    .put("backup", archiveHeader).toString().toByteArray(Charsets.UTF_8))
            }
            zip.entry(TRAINING) { write(payload.getJSONObject("data").toString().toByteArray(Charsets.UTF_8)) }
            if (blocks != null) for (index in 0 until blocks.length()) {
                zip.entry(routeName(index)) {
                    openBackupBase64(blocks.getJSONObject(index).getString("data"), MAX_JSON_BACKUP_DOCUMENT_BYTES)
                        .use { it.copyTo(this) }
                }
            }
        }
    }

    /** The JSON adapter preserves the existing preview and confirmation behavior for all import surfaces. */
    fun readLegacyOrArchive(input: InputStream): String {
        val source = PushbackInputStream(input.buffered(), 4)
        val prefix = ByteArray(4)
        var length = 0
        while (length < prefix.size) {
            val count = source.read(prefix, length, prefix.size - length)
            if (count < 0) break
            check(count > 0) { "Backup stream stalled" }
            length += count
        }
        source.unread(prefix, 0, length)
        if (!prefix.contentEquals(byteArrayOf(80, 75, 3, 4))) {
            return readUtf8Document(source, MAX_JSON_BACKUP_DOCUMENT_BYTES, "Backup")
        }
        return ZipInputStream(source).use { zip ->
            fun expect(name: String) {
                val entry = zip.nextEntry
                require(entry?.name == name && !entry.isDirectory) { "Missing or unexpected archive entry" }
            }
            val limit = supportedJsonBackupDocumentBytes()
            var remaining = limit.toLong()
            expect(MANIFEST)
            val manifestText = readUtf8Document(zip, limit, "Backup manifest")
            remaining -= manifestText.toByteArray(Charsets.UTF_8).size
            val manifest = JSONObject(manifestText)
            require(manifest.getString("format") == ARCHIVE_VERSION && manifest.getInt("version") == 3)
            val backup = manifest.getJSONObject("backup")
            expect(TRAINING)
            require(remaining > 0)
            val training = readUtf8Document(zip, remaining.toInt(), "Training data")
            remaining -= training.toByteArray(Charsets.UTF_8).size
            backup.put("data", JSONObject(training))
            binaryBlocks(backup)?.let { blocks ->
                require(blocks.length() <= 10_000)
                for (index in 0 until blocks.length()) {
                    expect(routeName(index))
                    val encoded = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var bytes = 0L
                    Base64.getEncoder().wrap(encoded).use { output ->
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            check(read > 0)
                            bytes += read
                            if ((bytes + 2L) / 3L * 4L > remaining) throw BackupLimitExceededException()
                            output.write(buffer, 0, read)
                        }
                    }
                    require(bytes > 0) { "Empty binary route entry" }
                    remaining -= encoded.size()
                    blocks.getJSONObject(index).put("data", encoded.toString("US-ASCII"))
                }
            }
            require(zip.nextEntry == null) { "Unexpected files in backup archive" }
            backup.toString().also {
                if (it.length > limit) throw BackupLimitExceededException()
            }
        }
    }

    private fun binaryBlocks(payload: JSONObject): JSONArray? {
        val points = payload.optJSONObject("cardio")?.optJSONObject("points") ?: return null
        return if (points.optString("encoding") == CardioBinaryTrackTransport.BLOCK_ENCODING)
            points.getJSONArray("blocks") else null
    }

    private fun JSONObject.without(excluded: String): JSONObject = JSONObject().also { copy ->
        keys().forEach { key -> if (key != excluded) copy.put(key, get(key)) }
    }

    private fun routeName(index: Int): String = "routes/$index.bin.gz"

    private inline fun ZipOutputStream.entry(name: String, writeContents: ZipOutputStream.() -> Unit) {
        putNextEntry(ZipEntry(name))
        writeContents()
        closeEntry()
    }
}
