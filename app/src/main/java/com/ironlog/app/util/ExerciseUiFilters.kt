package com.ironlog.app.util

import com.ironlog.app.data.model.LegacyExerciseShape
import kotlinx.serialization.json.Json
import java.util.Locale

private fun norm(value: String?): String = value.orEmpty()
    .replace(Regex("([a-z])([A-Z])"), "$1 $2")
    .lowercase(Locale.US)
    .replace(Regex("[^a-z0-9]+"), " ")
    .trim()

fun getExerciseFilterSummary(exercise: LegacyExerciseShape, maxItems: Int = 6): String {
    val muscles = buildList {
        addAll(exercise.primaryMuscles)
        addAll(exercise.secondaryMuscles)
        exercise.primaryMuscle?.let { add(it) }
    }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    return muscles.take(maxItems).joinToString(" · ")
}

fun matchesExerciseFilter(exercise: LegacyExerciseShape, filter: String?): Boolean {
    val f = norm(filter)
    if (f.isBlank()) return true
    val haystack = listOf(
        exercise.name,
        exercise.primaryMuscle.orEmpty(),
        exercise.primaryMuscles.joinToString(" "),
        exercise.secondaryMuscles.joinToString(" "),
        exercise.equipment,
        exercise.category,
        exercise.movementPattern.orEmpty(),
        exercise.difficulty.orEmpty(),
        exercise.equipmentDetail.orEmpty(),
    ).joinToString(" ").let(::norm)
    return haystack.contains(f)
}

fun buildFilterChipOptions(exercises: List<LegacyExerciseShape>, includeCategory: Boolean = true, includeEquipment: Boolean = true): List<String> {
    val set = linkedSetOf<String>()
    exercises.forEach { ex ->
        ex.primaryMuscles.forEach { if (it.isNotBlank()) set += it }
        ex.primaryMuscle?.takeIf { it.isNotBlank() }?.let { set += it }
        ex.secondaryMuscles.forEach { if (it.isNotBlank()) set += it }
        if (includeEquipment && ex.equipment.isNotBlank()) set += ex.equipment
        if (includeCategory && ex.category.isNotBlank()) set += ex.category.replaceFirstChar { it.titlecase(Locale.US) }
    }
    return set.sorted()
}

/**
 * Ranked exercise search (docs/search/RANKING_SPEC.md). A blank query returns [exercises] unchanged so
 * browsing order is preserved; otherwise results are unique by ID in IronLog's ranking order.
 */
fun queryExerciseSearch(exercises: List<LegacyExerciseShape>, query: String): List<LegacyExerciseShape> =
    com.ironlog.app.domain.search.ExerciseSearch.search(exercises, query).map { it.exercise }

fun normalizeExerciseNameKey(name: String): String =
    name.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trimEnd('_')

internal fun decodeExerciseAliases(value: String?): List<String> =
    value?.let { runCatching { Json.decodeFromString<List<String>>(it) }.getOrDefault(emptyList()) }
        .orEmpty()

/** The alternate name that explains why [exercise] appeared for [query], for "Also known as" rows. */
internal fun exerciseAliasMatchingQuery(exercise: LegacyExerciseShape, query: String): String? {
    if (query.isBlank() || query.trim() == exercise.name) return null
    return com.ironlog.app.domain.search.ExerciseSearch.matchedAlias(exercise, query)
}

/** True only when [query] is exactly one of [exercise]'s alternate names; used to avoid duplicate creation. */
internal fun exerciseAliasExactlyMatchingQuery(exercise: LegacyExerciseShape, query: String): String? {
    val spelling = query.trim()
    if (spelling.isBlank() || spelling == exercise.name) return null
    val key = norm(spelling)
    return exercise.aliases.firstOrNull { it == spelling }
        ?: exercise.aliases.firstOrNull { norm(it) == key && norm(exercise.name) != key }
}
