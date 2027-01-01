package com.ironlog.app.data.export

import com.ironlog.app.data.objectbox.CardioSessionEntity
import com.ironlog.app.data.objectbox.CardioTrackPointEntity
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.json.JSONObject

/** Auto backup may reuse compressed route blocks. Each published backup is independently restorable. */
internal class CardioBackupBlockCache(private val directory: File) {
    fun encode(
        session: CardioSessionEntity,
        count: Long,
        read: ((CardioTrackPointEntity) -> Unit) -> Unit,
    ): JSONObject {
        if (session.status != "COMPLETED" || !directory.isDirectory && !directory.mkdirs()) {
            return CardioBinaryTrackTransport.encode(count, read)
        }
        val signature = CardioBinaryTrackTransport.signature(count, read)
        val destination = File(directory, "route-$signature.json")
        val cached = runCatching {
            if (destination.length() !in 1L..MAX_CACHE_ENTRY_BYTES) return@runCatching null
            JSONObject(destination.readText()).also { block ->
                require(block.getString("encoding") == CardioBinaryTrackTransport.ENCODING)
                require(block.getLong("count") == count)
                require(block.getString("signature") == signature)
                require(block.getString("encodedDigest") == digest(block.getString("data")))
            }
        }.getOrNull()
        if (cached != null) {
            destination.setLastModified(System.currentTimeMillis())
            return cached.apply { remove("signature"); remove("encodedDigest") }
        }
        val encoded = CardioBinaryTrackTransport.encode(count, read)
        if (encoded.getString("data").length < MAX_CACHE_ENTRY_BYTES) runCatching {
            val temporary = File.createTempFile("route-", ".part", directory)
            try {
                encoded.put("signature", signature)
                encoded.put("encodedDigest", digest(encoded.getString("data")))
                temporary.writeText(encoded.toString())
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                encoded.remove("signature")
                encoded.remove("encodedDigest")
                temporary.delete()
            }
        }
        return encoded
    }

    fun prune() {
        var bytes = 0L
        directory.listFiles().orEmpty().filter { it.name.matches(CACHE_NAME) }
            .sortedByDescending { it.lastModified() }.forEach { entry ->
                bytes += entry.length()
                if (bytes > MAX_CACHE_BYTES) entry.delete()
            }
    }

    companion object {
        private const val MAX_CACHE_ENTRY_BYTES = 24L * 1024 * 1024
        private const val MAX_CACHE_BYTES = 64L * 1024 * 1024
        private val CACHE_NAME = Regex("route-[0-9a-f]{64}\\.json")
        private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.US_ASCII)).joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
