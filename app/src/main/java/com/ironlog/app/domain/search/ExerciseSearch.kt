package com.ironlog.app.domain.search

import com.ironlog.app.data.model.LegacyExerciseShape

/**
 * App-facing search over the exercise lists the screens already hold.
 *
 * The engine is a disposable in-memory index over exactly the list being searched (RANKING_SPEC 1, 9).
 * It is cached by list identity and, when a screen hands over a new list instance, by a content
 * fingerprint of every searchable field. A catalog update or a custom exercise create, edit, delete or
 * restore therefore produces a different fingerprint and a fresh index; nothing can serve stale results.
 * ObjectBox stays the source of truth and no schema is involved.
 */
object ExerciseSearch {
    private const val CACHE_SIZE = 3

    private class Entry(val source: List<LegacyExerciseShape>, val fingerprint: Long, val engine: ExerciseSearchEngine)

    private val lock = Any()
    private val entries = ArrayDeque<Entry>()
    private var lastQuery: String? = null
    private var lastEngine: ExerciseSearchEngine? = null
    private var lastHits: Map<String, ExerciseSearchHit> = emptyMap()

    data class Result(val exercise: LegacyExerciseShape, val matchedAlias: String?)

    fun search(exercises: List<LegacyExerciseShape>, query: String): List<Result> {
        if (ExerciseSearchText.norm(query).isEmpty()) return exercises.map { Result(it, null) }
        val engine = engineFor(exercises)
        val hits = engine.search(query)
        val byId = exercises.associateBy { it.id }
        synchronized(lock) {
            lastQuery = query
            lastEngine = engine
            lastHits = hits.associateBy { it.id }
        }
        return hits.mapNotNull { hit -> byId[hit.id]?.let { Result(it, hit.matchedAlias) } }
    }

    /** The alias that explains why [exercise] appeared for [query], from the latest search when possible. */
    fun matchedAlias(exercise: LegacyExerciseShape, query: String): String? {
        synchronized(lock) {
            if (query == lastQuery) lastHits[exercise.id]?.let { return it.matchedAlias }
        }
        return ExerciseSearchEngine(listOf(exercise.toSearchable())).matchedAlias(exercise.id, query)
    }

    internal fun engineFor(exercises: List<LegacyExerciseShape>): ExerciseSearchEngine {
        synchronized(lock) {
            entries.firstOrNull { it.source === exercises }?.let { return it.engine }
        }
        val fingerprint = fingerprint(exercises)
        synchronized(lock) {
            entries.firstOrNull { it.fingerprint == fingerprint && it.source.size == exercises.size }?.let { found ->
                entries.remove(found)
                entries.addFirst(Entry(exercises, fingerprint, found.engine))
                return found.engine
            }
        }
        val engine = ExerciseSearchEngine(exercises.map { it.toSearchable() })
        synchronized(lock) {
            entries.addFirst(Entry(exercises, fingerprint, engine))
            while (entries.size > CACHE_SIZE) entries.removeLast()
        }
        return engine
    }

    private fun fingerprint(exercises: List<LegacyExerciseShape>): Long {
        var h = 1125899906842597L
        fun mix(value: String?) { h = 31 * h + (value?.hashCode() ?: 0) }
        for (ex in exercises) {
            mix(ex.id); mix(ex.name); ex.aliases.forEach(::mix); mix(ex.equipment); mix(ex.category)
            mix(ex.movementPattern); mix(ex.difficulty); ex.primaryMuscles.forEach(::mix); mix(ex.primaryMuscle); ex.secondaryMuscles.forEach(::mix)
            h = 31 * h + 7
        }
        return h
    }
}

fun LegacyExerciseShape.toSearchable(): SearchableExercise = SearchableExercise(
    id = id,
    name = name,
    aliases = aliases,
    equipment = equipment,
    category = category,
    movementPattern = movementPattern.orEmpty(),
    primaryMuscles = (listOfNotNull(primaryMuscle?.takeIf { it.isNotBlank() && it !in primaryMuscles }) + primaryMuscles),
    secondaryMuscles = secondaryMuscles,
    difficulty = difficulty.orEmpty(),
)
