package com.ironlog.app.domain.search

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Runs docs/search/search-fixture.json on the shared catalog snapshot and requires the exact golden
 * order (IDs, tiers, scores, matched aliases) that tools/search/ironlog_search_ref.py produced. The web
 * port runs the same files, so a pass here and there means identical top results on both platforms.
 */
class ExerciseSearchFixtureTest {
    private val docs = File(requireNotNull(System.getProperty("user.dir"))).resolve("../docs/search")
    private val catalog = JSONObject(docs.resolve("catalog-snapshot.json").readText()).getJSONArray("exercises").let { arr ->
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }
    private val fixture = JSONObject(docs.resolve("search-fixture.json").readText())
    private val golden = JSONObject(docs.resolve("search-golden.json").readText()).getJSONObject("cases")

    private fun strings(arr: JSONArray?): List<String> = if (arr == null) emptyList() else (0 until arr.length()).map { arr.getString(it) }

    private fun searchable(o: JSONObject) = SearchableExercise(
        id = o.getString("id"),
        name = o.getString("name"),
        aliases = strings(o.optJSONArray("aliases")),
        equipment = o.optString("equipment"),
        category = o.optString("category"),
        movementPattern = o.optString("movementPattern"),
        primaryMuscles = strings(o.optJSONArray("primaryMuscles")),
        secondaryMuscles = strings(o.optJSONArray("secondaryMuscles")),
        difficulty = o.optString("difficulty"),
    )

    private fun passesFilter(o: JSONObject, filter: JSONObject?): Boolean {
        if (filter == null) return true
        if (filter.has("equipment") && !o.optString("equipment").equals(filter.getString("equipment"), ignoreCase = true)) return false
        if (filter.has("muscle")) {
            val muscle = filter.getString("muscle").lowercase()
            val all = (strings(o.optJSONArray("primaryMuscles")) + strings(o.optJSONArray("secondaryMuscles"))).map { it.lowercase() }
            if (muscle !in all) return false
        }
        return true
    }

    private val fullEngine = ExerciseSearchEngine(catalog.map(::searchable))

    private fun engineFor(filter: JSONObject?): ExerciseSearchEngine =
        if (filter == null) fullEngine else ExerciseSearchEngine(catalog.filter { passesFilter(it, filter) }.map(::searchable))

    @Test
    fun `every fixture case reproduces the golden order, tiers, scores and aliases`() {
        val cases = fixture.getJSONArray("cases")
        val mismatches = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val id = case.getString("id")
            val engine = engineFor(case.optJSONObject("filter"))
            val hits = engine.search(case.getString("query"))
            val expected = golden.getJSONArray(id)
            val rows = (0 until expected.length()).map { expected.getJSONObject(it) }
            val expectedRows = rows.filter { it.has("id") }
            val expectedTotal = rows.first { it.has("total") }.getInt("total")
            val actual = hits.take(expectedRows.size).map { "${it.id}|${it.tier}|${it.score}|${it.matchedAlias}" }
            val wanted = expectedRows.map {
                "${it.getString("id")}|${it.getInt("tier")}|${it.getInt("score")}|${if (it.isNull("matchedAlias")) null else it.getString("matchedAlias")}"
            }
            if (actual != wanted || hits.size != expectedTotal) {
                mismatches += "$id: total ${hits.size} vs $expectedTotal\n  got  $actual\n  want $wanted"
            }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    @Test
    fun `retrieval keeps every full scan result, so recall never decides the order`() {
        val cases = fixture.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val engine = engineFor(case.optJSONObject("filter"))
            val query = case.getString("query")
            val full = engine.search(query, fullScan = true).map { it.id }
            val candidates = engine.fallbackCandidates(query)
            val dropped = full.filter { it !in candidates }
            assertTrue("${case.getString("id")} retrieval dropped $dropped", dropped.isEmpty())
            assertEquals(case.getString("id"), full, engine.search(query).map { it.id })
        }
    }

    @Test
    fun `an empty platform index still finds exact names and aliases, and the fallback finds the rest`() {
        val query = "DB incline press"
        assertTrue(fullEngine.search(query, externalCandidates = emptySet()).isEmpty())
        assertEquals("air_bike", fullEngine.search("Air Bike", externalCandidates = emptySet()).first().id)
        assertEquals("incline_dumbbell_press", fullEngine.search(query).first().id)
    }

    @Test
    fun `commons text distance treats an adjacent swap as one edit and respects the threshold`() {
        assertEquals(1, ExerciseSearchText.osa("sqaut", "squat", 1))
        assertEquals(-1, ExerciseSearchText.osa("sqaut", "squad", 1))
        assertEquals(-1, ExerciseSearchText.osa("press", "pull", 1))
        assertEquals(0, ExerciseSearchText.osa("curl", "curl", 0))
    }

    @Test
    fun `normalisation folds case, accents, apostrophes and punctuation the same way as the spec`() {
        assertEquals("farmers walk", ExerciseSearchText.norm("Farmer’s  Walk"))
        assertEquals("3 4 sit up", ExerciseSearchText.norm("3/4 Sit-Up"))
        assertEquals("cafe chin up", ExerciseSearchText.norm("Café chinUp"))
        assertEquals("bicep", ExerciseSearchText.stem("biceps"))
        assertEquals("press", ExerciseSearchText.stem("presses"))
        assertEquals("up", ExerciseSearchText.stem("ups"))
    }
}
