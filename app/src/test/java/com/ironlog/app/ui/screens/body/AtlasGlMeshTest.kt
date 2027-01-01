package com.ironlog.app.ui.screens.body

import java.io.EOFException
import java.io.File
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AtlasGlMeshTest {
    private val directory = File("src/main/assets/ironlog/atlas")
    private val file = directory.resolve("figure.bin")
    private fun load() = file.inputStream().use { AtlasGlMesh.load(it) }

    @Test fun projectionsAndMeshUseTheSameFiftyBilateralTargets() {
        val registry = JSONObject(directory.resolve("projections.json").readText()).getJSONArray("muscles")
        val ids = (0 until registry.length()).map { registry.getJSONObject(it).getString("id") }.toSet()
        val parts = load().parts
        assertEquals(50, ids.size)
        assertEquals(52, parts.size)
        assertEquals(ids, parts.filter { it.role == "muscle" }.map { it.id }.toSet())
        assertEquals(setOf("base", "detail"), parts.filter { it.id.isEmpty() }.map { it.role }.toSet())
        for (part in parts.filter { it.role == "muscle" }) {
            val offsets = 0 until part.vertices.limit() step ATLAS_VERTEX_SHORTS
            assertTrue(part.id, offsets.any { part.vertices[it] < 0f })
            assertTrue(part.id, offsets.any { part.vertices[it] > 0f })
        }
    }

    @Test fun directBuffersAreReadyToDrawAndFitAtEveryYaw() {
        val parts = load().parts
        assertEquals(92_476, parts.sumOf { it.vertices.remaining() / ATLAS_VERTEX_SHORTS })
        assertEquals(504_540, parts.sumOf { it.indices.remaining() })
        assertEquals(2, parts.count { it.firstVertex == 0 })
        var end = 0
        for ((slot, part) in parts.withIndex()) {
            val v = part.vertices
            val indices = part.indices
            if (part.firstVertex != 0) assertEquals(end, part.firstVertex)
            end = part.firstVertex + v.limit() / ATLAS_VERTEX_SHORTS
            assertTrue(end <= 65535)
            assertTrue(v.isDirect && indices.isDirect)
            assertEquals(ByteOrder.nativeOrder(), v.order())
            assertEquals(ByteOrder.nativeOrder(), indices.order())
            assertEquals(0, v.position())
            assertEquals(0, indices.position())
            assertEquals(0, indices.limit() % 3)
            for (i in 0 until indices.limit()) {
                assertTrue((indices[i].toInt() and 0xFFFF) in part.firstVertex until end)
            }
            for (i in 0 until v.limit() step ATLAS_VERTEX_SHORTS) {
                val x = v[i] / 64f
                val y = v[i + 1] / 64f + 500f
                val z = v[i + 2] / 64f
                assertEquals(slot, v[i + 3].toInt())
                // The radius bounds horizontal projection over a complete turn.
                assertTrue(x * x + z * z < 264f * 264f && y in 0f..1000f)
                val nx = v[i + 4] / 32767f
                val ny = v[i + 5] / 32767f
                val nz = v[i + 6] / 32767f
                assertEquals(1f, nx * nx + ny * ny + nz * nz, 0.0001f)
            }
        }
    }

    @Test fun bothHalvesFaceTheCorrectCameraAfterMirroring() {
        val parts = load().parts
        for ((id, sign) in mapOf("midChest" to 1, "lats" to -1)) {
            val part = parts.single { it.id == id }
            val v = part.vertices
            fun vertex(i: Int) = ((part.indices[i].toInt() and 0xFFFF) - part.firstVertex) * ATLAS_VERTEX_SHORTS
            val area = FloatArray(2)
            for (i in 0 until part.indices.limit() step 3) {
                val a = vertex(i)
                val b = vertex(i + 1)
                val c = vertex(i + 2)
                area[if (v[a] < 0) 0 else 1] +=
                    ((v[b] - v[a]) * (v[c + 1] - v[a + 1]) - (v[c] - v[a]) * (v[b + 1] - v[a + 1])) / 4096f
            }
            assertTrue(id, area.all { it * sign > 0 })
            assertEquals(area[0], area[1], 0.5f)
        }
    }

    @Test fun corruptHeaderOversizedPatchAndTruncationFailClosed() {
        val bytes = file.readBytes()
        assertThrows(EOFException::class.java) { AtlasGlMesh.load(bytes.inputStream(0, bytes.size - 1)) }
        val oversized = bytes.copyOf()
        // The base header starts at byte 5. Two grids of 255 × 255 overflow unsigned short indexing.
        for (i in listOf(8, 9, 11, 12)) oversized[i] = -1
        assertThrows(IllegalArgumentException::class.java) { AtlasGlMesh.load(oversized.inputStream()) }
        bytes[3] = 0
        assertThrows(IllegalArgumentException::class.java) { AtlasGlMesh.load(bytes.inputStream()) }
    }
}
