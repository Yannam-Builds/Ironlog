package com.ironlog.app.ui.screens.body

import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NamedAnatomyContextTest {
    private val root = File("src/main/assets/ironlog/anatomy")
    @Test fun `context retains pinned skin identity and exact named projection`() {
        val context = JSONObject(File(root, "named_anatomy_context_v1.json").readText())
        val detailFile = File(root, "named_anatomy_v1.json")
        val detail = JSONObject(detailFile.readText())
        assertEquals("FMA7163", context.getString("conceptId"))
        assertEquals("FJ2810", context.getString("elementId"))
        assertEquals("skin", context.getString("sourceName"))
        assertEquals(detail.getJSONObject("transform").getDouble("mmToPixels"), context.getJSONObject("transform").getDouble("mmToPixels"), 0.0)
        assertEquals(detail.getJSONObject("transform").getDouble("centerZmm"), context.getJSONObject("transform").getDouble("centerZmm"), 0.0)
        val hash = MessageDigest.getInstance("SHA-256").digest(detailFile.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals(hash, context.getString("namedAssetSha256"))
        for (side in listOf("front", "back")) {
            val geometry = context.getJSONObject("views").getJSONObject(side)
            assertEquals(0, geometry.getInt("roundtripMismatchPixels"))
            assertTrue(geometry.getJSONArray("bounds").getInt(1) < 0) // Real source head extends above old muscle-only envelope.
            assertTrue(geometry.getString("path").startsWith("M"))
        }
    }
    @Test fun `bilateral named view preserves independent identities and unsupported head evidence`() {
        val pieces = parseNamedAnatomy(File(root, "named_anatomy_v1.json").readText(), includeBilateral = true)
        assertEquals(60, pieces.size)
        assertEquals(2, pieces.count { it.key == "bicepsLong" })
        assertEquals(2, pieces.count { it.key == "vastusIntermedius" })
        assertTrue(pieces.filter { it.key == "vastusIntermedius" }.all { it.evidenceKey == null })
        assertEquals("Upper Chest (Clavicular)", namedAnatomyLabel(pieces.first { it.key == "upperChest" }))
    }
}
