package com.ironlog.app.ui.screens.body

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BodyMuscleMappingTest {
    private val raw = File("src/main/assets/ironlog/atlas/projections.json").readText()

    @Test fun `distinct muscle heads only read their own workload`() {
        val muscles = parseAtlasProjection(raw).muscles
        val families = mapOf(
            "biceps" to listOf("bicepsLong", "bicepsShort"),
            "triceps" to listOf("tricepsLong", "tricepsLateral", "tricepsMedial"),
            "chest" to listOf("upperChest", "midChest", "lowerChest"),
            "abs" to listOf("upperAbs", "lowerAbs"),
        )
        for ((parent, heads) in families) {
            for (head in heads) {
                val part = muscles.getValue(head)
                assertEquals(head, part.key)
                assertNull(part.estimate(mapOf(parent to 0.7)))
                val scores = mapOf(parent to 0.7, head to 0.3)
                assertEquals(0.3, part.estimate(scores)!!, 0.0001)
                for (other in heads - head) assertNull(muscles.getValue(other).estimate(scores))
            }
        }
        for (id in listOf("frontDelts", "sideDelts", "rearDelts", "lats", "brachialis")) {
            assertEquals(id, muscles.getValue(id).key)
        }
    }

    @Test fun `shared muscle estimates explicitly name the modeled group`() {
        val muscles = parseAtlasProjection(raw).muscles
        val shared = mapOf(
            "vastusLateralis" to ("quads" to "Quads"),
            "bicepsFemoris" to ("hamstrings" to "Hamstrings"),
            "gluteMaximus" to ("glutes" to "Glutes"),
            "gluteMedius" to ("abductors" to "Abductors"),
            "upperTrap" to ("traps" to "Traps"),
            "teresMajor" to ("upperBack" to "Upper back"),
            "brachioradialis" to ("forearms" to "Forearms"),
            "gastrocMedial" to ("calves" to "Calves"),
        )
        for ((id, keyAndLabel) in shared) {
            val (key, label) = keyAndLabel
            val part = muscles.getValue(id)
            val scores = mapOf(id to 0.99, key to 0.5)
            assertEquals(key, part.key)
            assertEquals(label, part.evidenceLabel)
            assertEquals("$label · 50% estimated readiness", part.summary(scores, emptySet()))
            assertEquals("$label · Pain flagged", part.summary(scores, setOf(key)))
            assertEquals("$label · No data", part.summary(emptyMap(), emptySet()))
        }
    }

    @Test fun `unmodeled anatomy stays neutral even when every workload has a score`() {
        val muscles = parseAtlasProjection(raw).muscles
        val unmodeled = setOf("anconeus", "scm", "serratus", "sartorius", "tibialis", "fibularis")
        val scores = BODY_REGIONS.associate { it.key to 0.9 }
        assertEquals(unmodeled, muscles.filterValues { it.key == null }.keys)
        for (id in unmodeled) {
            val part = muscles.getValue(id)
            assertNull(part.evidenceLabel)
            assertNull(part.estimate(scores))
            assertEquals("No independent workload estimate", part.summary(scores, scores.keys))
        }
    }

    @Test fun `projection rejects unsupported schema duplicate IDs coarse recovery keys and invalid sides`() {
        fun rejected(edit: (JSONObject) -> Unit) {
            val root = JSONObject(raw)
            edit(root)
            assertThrows(IllegalArgumentException::class.java) { parseAtlasProjection(root.toString()) }
        }
        rejected { it.put("version", 99) }
        rejected { root ->
            val muscles = root.getJSONArray("muscles")
            muscles.put(muscles.getJSONObject(0))
        }
        rejected { it.getJSONArray("muscles").getJSONObject(0).put("key", "Arms") }
        rejected { root ->
            val front = root.getJSONArray("front")
            val part = (0 until front.length()).map { front.getJSONObject(it) }.first { it.has("side") }
            part.put("side", "middle")
        }
    }

    @Test fun `display projection never broadcasts coarse arms score`() {
        assertTrue(buildDisplayReadiness(mapOf("Arms" to 0.2)).isEmpty())
        assertEquals(mapOf("biceps" to 0.2), buildDisplayReadiness(mapOf("biceps" to 0.2)))
        assertFalse(BODY_REGIONS.any { it.key == "arms" })
    }
}
