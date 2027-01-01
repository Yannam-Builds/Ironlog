package com.ironlog.app.ui.screens.body

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class NamedAnatomyAssetTest {
    private fun pieces() = parseNamedAnatomy(File("src/main/assets/ironlog/anatomy/named_anatomy_v1.json").readText())

    @Test fun `arm heads retain different source identities and geometry`() {
        val keys = setOf("bicepsLong", "bicepsShort", "tricepsLong", "tricepsLateral", "tricepsMedial")
        val heads = pieces().filter { it.key in keys }
        assertEquals(keys, heads.map { it.key }.toSet())
        assertEquals(5, heads.map { it.id }.distinct().size)
        assertEquals(5, heads.map { it.front }.distinct().size)
        heads.forEach { assertEquals(it.key, it.evidenceKey); assertTrue(it.name.contains("right")) }
    }

    @Test fun `deep leg anatomy does not inherit an unsupported group readiness score`() {
        val deep = pieces().single { it.key == "vastusIntermedius" }
        assertEquals("quads", deep.parent)
        assertNull(deep.evidenceKey)
        assertTrue(deep.front.isNotBlank())
        assertTrue(deep.back.isNotBlank())
        val calfHeads = pieces().filter { it.key in setOf("gastrocnemiusMedial", "gastrocnemiusLateral", "soleus") }
        assertEquals(3, calfHeads.size)
        assertTrue(calfHeads.all { it.evidenceKey == null })
    }

    @Test fun `missing source geometry is never substituted with unrelated anatomy`() {
        assertTrue(pieces().none { it.key in setOf("lats", "abs", "upperAbs", "lowerAbs") })
        assertTrue(pieces().all { it.front.startsWith("M") && it.back.startsWith("M") })
    }
}
