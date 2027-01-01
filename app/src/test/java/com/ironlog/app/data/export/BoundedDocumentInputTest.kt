package com.ironlog.app.data.export

import org.junit.Assert.*
import org.junit.Test

class BoundedDocumentInputTest {
    @Test fun exactLimitAndBomAreAcceptedWithoutTruncatingUnicode() {
        val text = "\uFEFFCafé"
        assertEquals("Café", readUtf8Document(text.byteInputStream(), text.toByteArray().size))
    }

    @Test fun oversizedUnknownLengthStreamStopsAtOneBytePastTheLimit() {
        val input = object : java.io.InputStream() {
            var count = 0
            override fun read(): Int { count++; return 'x'.code }
        }
        assertThrows(IllegalArgumentException::class.java) { readUtf8Document(input, 16) }
        assertEquals(17, input.count)
    }

    @Test fun malformedUtf8AndBlankDocumentsAreRejected() {
        assertThrows(Exception::class.java) { readUtf8Document(byteArrayOf(0xC3.toByte(), 0x28).inputStream(), 10) }
        assertThrows(IllegalArgumentException::class.java) { readUtf8Document("  ".byteInputStream(), 10) }
    }
}
