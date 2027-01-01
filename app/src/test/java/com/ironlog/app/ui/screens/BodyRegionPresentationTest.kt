package com.ironlog.app.ui.screens

import com.ironlog.app.ui.screens.body.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class BodyRegionPresentationTest {
    @Test fun `the two projections cover every muscle bilaterally without duplicate inset paths`() {
        val atlas = parseAtlasProjection(File("src/main/assets/ironlog/atlas/projections.json").readText())
        val catalog = atlas.muscles.values
        assertEquals(50, catalog.size)
        assertEquals(catalog.size, catalog.map { it.label }.distinct().size)
        assertTrue(catalog.all { it.label.isNotBlank() && it.detail.isNotBlank() && it.group.isNotBlank() })
        val aggregateKeys = setOf("abs", "biceps", "triceps", "chest")
        assertEquals(BODY_REGIONS.map { it.key }.toSet() - aggregateKeys, catalog.mapNotNull { it.key }.toSet())
        for (view in listOf(atlas.front, atlas.back)) {
            assertTrue(view.first().outline)
            assertEquals(1, view.count { it.outline })
            assertEquals(view.size, view.distinctBy { it.path }.size)
            assertTrue(view.all { it.path.startsWith('M') && it.path.endsWith('Z') })
            assertTrue(view.filter { it.muscle == null }.all { it.side == null })
        }
        val targets = (atlas.front + atlas.back).filter { it.muscle != null }
        val expected = atlas.muscles.keys.flatMap { listOf(it to "left", it to "right") }.toSet()
        assertEquals(expected, targets.map { it.muscle!!.id to it.side }.toSet())
        assertTrue(atlas.front.any { it.muscle?.key == "frontDelts" })
        assertTrue(atlas.back.any { it.muscle?.key == "rearDelts" })
        assertTrue(atlas.back.any { it.muscle?.key == "lats" })
        assertTrue(atlas.back.any { it.muscle?.key == "abductors" })
    }

    @Test fun `display scores are finite bounded and restricted to body keys`() {
        val values = mapOf(
            "upperAbs" to Double.POSITIVE_INFINITY, "lats" to Double.NaN, "Arms" to 0.9,
            "midChest" to -1.0, "sideDelts" to 1.5, "quads" to 0.65,
        )
        assertEquals(mapOf("midChest" to 0.0, "sideDelts" to 1.0, "quads" to 0.65), buildDisplayReadiness(values))
    }
    @Test fun `pain flags map broad groups to exactly their canvas regions`() {
        assertEquals(setOf("chest", "upperChest", "midChest", "lowerChest", "frontDelts", "sideDelts", "rearDelts"), bodyPainRegions(setOf("Push", "Shoulders")))
        assertEquals(setOf("quads", "hamstrings", "calves", "glutes", "adductors", "abductors"), bodyPainRegions(setOf("Legs")))
        assertTrue(bodyPainRegions(setOf("Unknown")).isEmpty())
    }
    @Test fun `missing recovery data stays unknown instead of becoming fully recovered`() {
        assertTrue(buildDisplayReadiness(emptyMap()).isEmpty())
        assertEquals(mapOf("chest" to 0.4), buildDisplayReadiness(mapOf("chest" to 0.4)))
    }
    @Test fun `every visible region has a unique accessible name and source group`() {
        assertEquals(30, BODY_REGIONS.size)
        assertEquals(BODY_REGIONS.size, BODY_REGIONS.map { it.label }.toSet().size)
        assertTrue(BODY_REGIONS.all { it.group in setOf("Push", "Pull", "Shoulders", "Arms", "Legs", "Core") })
    }
}
