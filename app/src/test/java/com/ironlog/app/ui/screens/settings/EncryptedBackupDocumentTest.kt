package com.ironlog.app.ui.screens.settings

import com.ironlog.app.data.repository.EncryptedBackupCodec
import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class EncryptedBackupDocumentTest {
    @Test fun `generated snapshots use the same document byte limit as restore`() {
        validateEncryptedBackupSize(MAX_ENCRYPTED_BACKUP_DOCUMENT_BYTES.toLong())
        assertTrue(runCatching { validateEncryptedBackupSize(MAX_ENCRYPTED_BACKUP_DOCUMENT_BYTES.toLong() + 1) }.isFailure)
        assertTrue(runCatching { validateEncryptedBackupSize(0) }.isFailure)
    }
    @Test fun `document transport preserves existing encrypted format and exact passphrase`() {
        val phrase = "  synthetic passphrase  "
        val payload = "{\"synthetic\":\"training data\"}"
        val encrypted = EncryptedBackupCodec.encrypt(payload, phrase, phrase)
        val bytes = encrypted.toByteArray(Charsets.UTF_8)
        val read = readEncryptedBackupDocument(ByteArrayInputStream(bytes), bytes.size)
        assertEquals(encrypted, read)
        assertEquals(payload, EncryptedBackupCodec.decrypt(read, phrase))
        assertTrue(runCatching { EncryptedBackupCodec.decrypt(read, phrase.trim()) }.isFailure)
    }

    @Test fun `empty malformed and plain JSON documents cannot become encrypted restore input`() {
        listOf("", "  ", "not JSON", "{\"data\":{}}", "{\"schema\":\"OTHER\"}").forEach { invalid ->
            assertTrue(invalid, runCatching { readEncryptedBackupDocument(invalid.byteInputStream()) }.isFailure)
        }
    }

    @Test fun `legacy V1 envelopes retain the codecs default KDF and iteration compatibility`() {
        val phrase = "synthetic legacy phrase"
        val envelope = org.json.JSONObject(EncryptedBackupCodec.encrypt("legacy payload", phrase, phrase))
        envelope.remove("kdf")
        envelope.remove("iterations")
        val read = readEncryptedBackupDocument(envelope.toString().byteInputStream())
        assertEquals("legacy payload", EncryptedBackupCodec.decrypt(read, phrase))
    }

    @Test fun `reader refuses oversized input before allocating the whole document`() {
        val input = object : java.io.InputStream() {
            var consumed = 0
            override fun read(): Int { consumed++; return 'x'.code }
        }
        assertTrue(runCatching { readEncryptedBackupDocument(input, maxBytes = 16) }.isFailure)
        assertTrue("Reader must stop just beyond its byte limit", input.consumed <= 17)
    }

    @Test fun `invalid UTF8 is rejected instead of silently replacing encrypted bytes`() {
        assertTrue(runCatching {
            readEncryptedBackupDocument(ByteArrayInputStream(byteArrayOf(0xC3.toByte(), 0x28)))
        }.isFailure)
    }
}
