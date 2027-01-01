package com.ironlog.app.data.export

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

// Transport cap; actual reads additionally reserve heap for parsing and restore.
const val MAX_JSON_BACKUP_DOCUMENT_BYTES = 256 * 1024 * 1024

fun readUtf8Document(input: InputStream, maxBytes: Int, label: String = "Document"): String {
    require(maxBytes > 0)
    val effectiveLimit = if (maxBytes == MAX_JSON_BACKUP_DOCUMENT_BYTES) supportedJsonBackupDocumentBytes() else maxBytes
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0L
    while (true) {
        val requested = minOf(buffer.size.toLong(), effectiveLimit.toLong() - total + 1).toInt()
        val count = input.read(buffer, 0, requested)
        if (count < 0) break
        require(count > 0) { "$label could not be read from this provider." }
        total += count
        require(total <= effectiveLimit) { "$label exceeds the ${effectiveLimit / (1024 * 1024)} MB limit on this device." }
        output.write(buffer, 0, count)
    }
    val decoded = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray()))
        .toString().removePrefix("\uFEFF")
    require(decoded.isNotBlank()) { "$label is empty." }
    return decoded
}
