package com.ironlog.app.search

import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.appsearch.app.AppSearchSchema
import androidx.appsearch.app.AppSearchSession
import androidx.appsearch.app.GenericDocument
import androidx.appsearch.app.PutDocumentsRequest
import androidx.appsearch.app.SearchSpec
import androidx.appsearch.app.SetSchemaRequest
import androidx.appsearch.platformstorage.PlatformStorage
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.domain.search.ExerciseSearchEngine
import com.ironlog.app.domain.search.SearchableExercise
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Evidence for docs/search: on-device golden parity (Commons Text on ART), in-memory engine timings, and
 * the same catalog in AppSearch PlatformStorage (Android 12+) for cold index time, query latency and recall
 * against a full scan. Writes search-bench.json to the app's external files folder.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseSearchDeviceBenchmarkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val testAssets = instrumentation.context.assets
    private val target = instrumentation.targetContext

    private fun asset(name: String) = testAssets.open(name).bufferedReader().use { it.readText() }
    private fun strings(arr: JSONArray?) = if (arr == null) emptyList() else (0 until arr.length()).map { arr.getString(it) }

    private val catalog = JSONObject(asset("catalog-snapshot.json")).getJSONArray("exercises").let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            SearchableExercise(
                it.getString("id"), it.getString("name"), strings(it.optJSONArray("aliases")), it.optString("equipment"),
                it.optString("category"), it.optString("movementPattern"), strings(it.optJSONArray("primaryMuscles")),
                strings(it.optJSONArray("secondaryMuscles")), it.optString("difficulty"),
            )
        }
    }
    private val cases = JSONObject(asset("search-fixture.json")).getJSONArray("cases").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private val golden = JSONObject(asset("search-golden.json")).getJSONObject("cases")

    private fun pool(filter: JSONObject?): List<SearchableExercise> = if (filter == null) catalog else catalog.filter { ex ->
        (!filter.has("equipment") || ex.equipment.equals(filter.getString("equipment"), true)) &&
            (!filter.has("muscle") || (ex.primaryMuscles + ex.secondaryMuscles).any { it.equals(filter.getString("muscle"), true) })
    }

    private fun goldenIds(id: String) = golden.getJSONArray(id).let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.filter { it.has("id") }.map { it.getString("id") }
    }

    private fun percentile(values: List<Long>, p: Double): Long = values.sorted().let { it[((it.size - 1) * p).toInt()] }

    @Test
    fun parityTimingsAndAppSearchEvidence() {
        val report = JSONObject()
        report.put("device", "${Build.MANUFACTURER} ${Build.MODEL} API ${Build.VERSION.SDK_INT}")
        report.put("catalogSize", catalog.size)

        // 1. Golden parity on ART for every case, including filtered pools.
        val parityFailures = JSONArray()
        for (case in cases) {
            val got = ExerciseSearchEngine(pool(case.optJSONObject("filter"))).search(case.getString("query")).take(10).map { it.id }
            if (got != goldenIds(case.getString("id"))) parityFailures.put("${case.getString("id")}: $got")
        }
        report.put("goldenParityFailures", parityFailures)

        // 2. In-memory engine: cold build, warm query latency, rough retained heap.
        val builds = (1..7).map { val t = SystemClock.elapsedRealtimeNanos(); ExerciseSearchEngine(catalog); (SystemClock.elapsedRealtimeNanos() - t) / 1000 }
        report.put("engineBuildMicrosFirst", builds.first())
        report.put("engineBuildMicrosMedian", builds.sorted()[builds.size / 2])
        val runtime = Runtime.getRuntime()
        System.gc(); Thread.sleep(300)
        val before = runtime.totalMemory() - runtime.freeMemory()
        val engine = ExerciseSearchEngine(catalog)
        System.gc(); Thread.sleep(300)
        val after = runtime.totalMemory() - runtime.freeMemory()
        report.put("engineRetainedHeapKbApprox", (after - before) / 1024)
        val queries = cases.filter { !it.has("filter") }.map { it.getString("query") }
        queries.forEach { engine.search(it) }
        val inMemory = ArrayList<Long>()
        repeat(30) { queries.forEach { q -> val t = SystemClock.elapsedRealtimeNanos(); engine.search(q); inMemory += (SystemClock.elapsedRealtimeNanos() - t) / 1000 } }
        report.put("inMemoryQueryMicros", JSONObject().put("p50", percentile(inMemory, .5)).put("p95", percentile(inMemory, .95)).put("n", inMemory.size))
        queries.forEach { legacySearch(it) }
        val legacy = ArrayList<Long>()
        repeat(30) { queries.forEach { q -> val t = SystemClock.elapsedRealtimeNanos(); legacySearch(q); legacy += (SystemClock.elapsedRealtimeNanos() - t) / 1000 } }
        report.put("legacyQueryMicros", JSONObject().put("p50", percentile(legacy, .5)).put("p95", percentile(legacy, .95)).put("n", legacy.size))

        // 3. AppSearch PlatformStorage (Android 12+) over the same catalog: raw fields, prefix matching.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            report.put("appSearchPlatformStorage", appSearchEvidence(engine, queries))
        } else {
            report.put("appSearchPlatformStorage", "unavailable below Android 12; in-memory path only")
        }

        val out = File(target.getExternalFilesDir(null), "search-bench.json")
        out.writeText(report.toString(2))
        Log.i("IronLogSearchBench", report.toString())
        assertTrue("golden parity failed on device: $parityFailures", parityFailures.length() == 0)
    }

    /** The pre-change ExerciseUiFilters.queryExerciseSearch, kept here only to time it on the same data. */
    private fun legacyNorm(value: String?): String = value.orEmpty()
        .replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase(java.util.Locale.US)
        .replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun legacySearch(query: String): List<SearchableExercise> {
        val q = legacyNorm(query)
        if (q.isBlank()) return catalog
        val words = q.split(" ").filter { it.length >= 2 }
        return catalog.map { ex ->
            val name = legacyNorm(ex.name)
            val aliases = ex.aliases.map(::legacyNorm)
            val hay = listOf(ex.name, ex.primaryMuscles.joinToString(" "), ex.secondaryMuscles.joinToString(" "),
                ex.equipment, ex.category, ex.movementPattern, ex.difficulty).joinToString(" ").let(::legacyNorm)
            val score = when {
                name == q -> 0
                q in aliases -> 1
                name.startsWith(q) -> 2
                name.contains(q) -> 3
                aliases.any { it.contains(q) } -> 3
                words.isNotEmpty() && words.all { name.contains(it) } -> 4
                words.isNotEmpty() && words.any { w -> name.split(" ").any { it.startsWith(w) && w.length >= 3 } } -> 5
                words.isNotEmpty() && words.all { hay.contains(it) } -> 6
                words.any { it.length >= 3 && hay.contains(it) } -> 7
                else -> 1000
            }
            score to ex
        }.filter { it.first < 1000 }.sortedWith(compareBy<Pair<Int, SearchableExercise>> { it.first }.thenBy { it.second.name }).map { it.second }
    }

    private fun appSearchEvidence(engine: ExerciseSearchEngine, queries: List<String>): JSONObject {
        val out = JSONObject()
        val session: AppSearchSession = PlatformStorage.createSearchSessionAsync(
            PlatformStorage.SearchContext.Builder(target, "ironlog_search_bench").build(),
        ).get()
        try {
            fun prop(name: String, repeated: Boolean) = AppSearchSchema.StringPropertyConfig.Builder(name)
                .setCardinality(if (repeated) AppSearchSchema.PropertyConfig.CARDINALITY_REPEATED else AppSearchSchema.PropertyConfig.CARDINALITY_OPTIONAL)
                .setIndexingType(AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                .setTokenizerType(AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                .build()
            val schema = AppSearchSchema.Builder("Exercise")
                .addProperty(prop("name", false)).addProperty(prop("aliases", true)).addProperty(prop("meta", true)).build()
            val t0 = SystemClock.elapsedRealtimeNanos()
            session.setSchemaAsync(SetSchemaRequest.Builder().addSchemas(schema).setForceOverride(true).build()).get()
            catalog.chunked(500).forEach { chunk ->
                val docs = chunk.map { ex ->
                    GenericDocument.Builder<GenericDocument.Builder<*>>("exercises", ex.id, "Exercise")
                        .setPropertyString("name", ex.name)
                        .setPropertyString("aliases", *ex.aliases.toTypedArray())
                        .setPropertyString("meta", *(listOf(ex.equipment, ex.category, ex.movementPattern) + ex.primaryMuscles + ex.secondaryMuscles).toTypedArray())
                        .build()
                }
                val result = session.putAsync(PutDocumentsRequest.Builder().addGenericDocuments(docs).build()).get()
                check(result.isSuccess) { "put failed ${result.failures}" }
            }
            out.put("coldIndexMillis", (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000)

            fun appSearchIds(query: String): Set<String> {
                val terms = engine.retrievalTerms(query).filter { it.isNotBlank() }.distinct()
                if (terms.isEmpty()) return emptySet()
                val spec = SearchSpec.Builder().setTermMatch(SearchSpec.TERM_MATCH_PREFIX).setResultCountPerPage(500).build()
                val results = session.search(terms.joinToString(" OR "), spec)
                val ids = LinkedHashSet<String>()
                try {
                    while (true) {
                        val page = results.nextPageAsync.get()
                        if (page.isEmpty()) break
                        page.forEach { ids += it.genericDocument.id }
                    }
                } finally {
                    results.close()
                }
                return ids
            }

            queries.forEach { appSearchIds(it) }
            val retrieve = ArrayList<Long>()
            val endToEnd = ArrayList<Long>()
            repeat(10) {
                queries.forEach { q ->
                    val t = SystemClock.elapsedRealtimeNanos()
                    val ids = appSearchIds(q)
                    val mid = SystemClock.elapsedRealtimeNanos()
                    engine.search(q, externalCandidates = ids)
                    val end = SystemClock.elapsedRealtimeNanos()
                    retrieve += (mid - t) / 1000
                    endToEnd += (end - t) / 1000
                }
            }
            out.put("retrieveMicros", JSONObject().put("p50", percentile(retrieve, .5)).put("p95", percentile(retrieve, .95)))
            out.put("retrievePlusRankMicros", JSONObject().put("p50", percentile(endToEnd, .5)).put("p95", percentile(endToEnd, .95)))

            // Recall: which full-scan top-10 results never reached the ranker through AppSearch (+ exact lookups)?
            val misses = JSONArray()
            var changedTop10 = 0
            for (q in queries) {
                val full = engine.search(q, fullScan = true).take(10).map { it.id }
                val via = engine.search(q, externalCandidates = appSearchIds(q)).take(10).map { it.id }
                val dropped = full.filter { it !in via }
                if (dropped.isNotEmpty()) misses.put("'$q' dropped $dropped")
                if (via != full) changedTop10++
            }
            out.put("unfilteredQueries", queries.size)
            out.put("queriesWhereTop10Changed", changedTop10)
            out.put("recallMisses", misses)
        } catch (e: Exception) {
            out.put("error", "${e::class.java.simpleName}: ${e.message}")
        } finally {
            runCatching { session.setSchemaAsync(SetSchemaRequest.Builder().setForceOverride(true).build()).get() }
            session.close()
        }
        return out
    }
}
