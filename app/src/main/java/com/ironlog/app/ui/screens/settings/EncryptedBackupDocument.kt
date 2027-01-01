package com.ironlog.app.ui.screens.settings

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import org.json.JSONObject

/** Bounds document-provider input before JSON parsing or expensive key derivation. */
internal const val MAX_ENCRYPTED_BACKUP_DOCUMENT_BYTES = com.ironlog.app.data.export.MAX_ENCRYPTED_BACKUP_BYTES

internal fun validateEncryptedBackupSize(bytes: Long, limit: Int = MAX_ENCRYPTED_BACKUP_DOCUMENT_BYTES) {
    val effectiveLimit = minOf(limit, com.ironlog.app.data.export.supportedJsonBackupDocumentBytes())
    require(bytes in 1..effectiveLimit.toLong()) { "Encrypted backup exceeds the supported document size. Use the full JSON export instead." }
}

internal fun readEncryptedBackupDocument(input: InputStream, maxBytes: Int = MAX_ENCRYPTED_BACKUP_DOCUMENT_BYTES): String {
    require(maxBytes > 0)
    val effectiveLimit = minOf(maxBytes, com.ironlog.app.data.export.supportedJsonBackupDocumentBytes())
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0L
    while (true) {
        val requested = minOf(buffer.size.toLong(), effectiveLimit.toLong() - total + 1).toInt()
        val count = input.read(buffer, 0, requested)
        if (count < 0) break
        require(count > 0) { "Document provider returned an unreadable stream." }
        total += count
        require(total <= effectiveLimit) { "Encrypted backup exceeds the supported document limit on this device." }
        output.write(buffer, 0, count)
    }
    val raw = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(output.toByteArray())).toString().removePrefix("\uFEFF")
    require(raw.isNotBlank()) { "The selected document is empty." }
    val envelope = try { JSONObject(raw) } catch (error: Exception) {
        throw IllegalArgumentException("The selected document is not a JSON encrypted backup.", error)
    }
    require(envelope.optString("schema") == "IRONLOG_ENCRYPTED_EXPORT_V1") {
        "Choose an IronLog encrypted snapshot. Use Data Portability for a plain JSON backup."
    }
    return raw
}
