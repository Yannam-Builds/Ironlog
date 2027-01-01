package com.ironlog.app.data.seed

import android.content.Context
import com.ironlog.app.util.ExerciseTrackingTypeNormalizer
import com.ironlog.app.data.model.ExerciseSeedEntry
import com.ironlog.app.data.model.ExerciseSeedPayload
import com.ironlog.app.data.objectbox.ExerciseEntity
import com.ironlog.app.data.objectbox.ExerciseMuscleEntity
import com.ironlog.app.data.objectbox.ObjectBox
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.util.decodeExerciseAliases
import com.ironlog.app.util.normalizeExerciseNameKey
import io.objectbox.BoxStore
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.math.max

class ExerciseSeed internal constructor(
    private val readAsset: (String) -> String,
    private val settingsRepository: SettingsRepository,
    private val store: BoxStore,
) {
    constructor(context: Context, settingsRepository: SettingsRepository = SettingsRepository()) : this(
        { path -> context.assets.open(path).bufferedReader().use { it.readText() } },
        settingsRepository,
        ObjectBox.store,
    )

    private val exerciseBox get() = store.boxFor(ExerciseEntity::class.java)
    private val muscleBox get() = store.boxFor(ExerciseMuscleEntity::class.java)
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    data class SeedResult(val seeded: Boolean, val reason: String? = null, val count: Int? = null)
    data class BackfillResult(val backfilled: Boolean, val reason: String? = null, val count: Int? = null)

    suspend fun seedExercisesIfNeeded(): SeedResult = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        if (settingsRepository.isExerciseSeedComplete()) {
            val repaired = repairExerciseTrackingTypes()
            return@withContext SeedResult(
                seeded = false,
                reason = if (repaired > 0) "already_seeded_repaired_tracking_types" else "already_seeded",
                count = repaired.takeIf { it > 0 },
            )
        }

        val rows = loadPayload().exercises.filter { !it.name.isNullOrBlank() }
        val existing = exerciseBox.all
        val existingKeys = existing.map { it.normalizedName }.toMutableSet()
        val insertedByKey = linkedMapOf<String, Pair<ExerciseEntity, ExerciseSeedEntry>>()
        val now = System.currentTimeMillis()

        val exercisesToPut = mutableListOf<ExerciseEntity>()
        for (entry in rows) {
            val name = entry.name.orEmpty().trim()
            val normalizedName = normalizeName(name)
            if (normalizedName.isBlank() || existingKeys.contains(normalizedName)) continue
            existingKeys.add(normalizedName)
            val entity = newExercise(entry, name, normalizedName, now)
            exercisesToPut += entity
            insertedByKey[normalizedName] = entity to entry
        }

        exercisesToPut.chunked(BATCH_SIZE).forEach { exerciseBox.put(it) }

        val muscleRows = insertedByKey.values.flatMap { (exercise, source) ->
            newMuscleEntities(exercise, source, now)
        }
        muscleRows.chunked(BATCH_SIZE).forEach { muscleBox.put(it) }

        settingsRepository.markExerciseSeedComplete()
        repairExerciseTrackingTypes()
        SeedResult(seeded = true, count = rows.size)
    }

    suspend fun backfillExerciseMusclesIfNeeded(): BackfillResult = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        if (muscleBox.count() > 0) {
            return@withContext BackfillResult(backfilled = false, reason = "already_populated")
        }

        val libraryByName = loadPayload().exercises
            .filter { !it.name.isNullOrBlank() }
            .associateBy { normalizeName(it.name) }

        val allExercises = exerciseBox.all
        val now = System.currentTimeMillis()
        val muscleRows = mutableListOf<ExerciseMuscleEntity>()
        for (exercise in allExercises) {
            val sourceEntry = libraryByName[exercise.normalizedName] ?: continue
            buildMuscleRows(sourceEntry).forEach { row ->
                muscleRows += ExerciseMuscleEntity().apply {
                    this.exercise.target = exercise
                    exerciseUid = exercise.uid
                    muscle = row.muscle
                    role = row.role
                    contributionFraction = row.contribution
                    createdAt = now
                    updatedAt = now
                }
            }
        }

        if (muscleRows.isEmpty()) return@withContext BackfillResult(backfilled = false, reason = "no_exercises_matched")
        muscleRows.chunked(BATCH_SIZE).forEach { muscleBox.put(it) }
        BackfillResult(backfilled = true, count = muscleRows.size)
    }

    internal suspend fun applyCatalogNameUpdate(): Boolean = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        if (settingsRepository.getStringBlocking(CATALOG_NAMES_V1) == "true") return@withContext false
        val update = json.decodeFromString(CatalogNameUpdate.serializer(), readAsset("ironlog/exercise_catalog_names_v1.json"))
        store.callInTx<Boolean> {
            if (settingsRepository.getStringBlocking(CATALOG_NAMES_V1) == "true") return@callInTx false
            val existing = exerciseBox.all
            val builtIn = existing.filter { !it.isCustom && (it.source.isBlank() || it.source == "built_in") }
            val byId = builtIn.associateBy { it.uid }
            val byName = builtIn.groupBy { normalizeName(it.name) }
            val now = System.currentTimeMillis()
            val aliasesByExercise = linkedMapOf<ExerciseEntity, MutableList<String>>()
            for (item in update.aliases) {
                val exercise = byId[item.id] ?: byName[normalizeName(item.name)]?.singleOrNull() ?: continue
                aliasesByExercise.getOrPut(exercise) { mutableListOf() }.add(item.alias)
            }
            for ((exercise, incoming) in aliasesByExercise) {
                val prior = decodeExerciseAliases(exercise.aliasesJson)
                val merged = (prior + incoming.filterNot { it == exercise.name }).distinct()
                if (merged == prior) continue
                exercise.aliasesJson = json.encodeToString(merged)
                exercise.updatedAt = now
                exerciseBox.put(exercise)
            }
            val occupiedIds = existing.mapTo(mutableSetOf()) { it.uid }
            val occupiedNames = existing.mapTo(mutableSetOf()) { normalizeName(it.name) }
            for (entry in update.additions) {
                val id = requireNotNull(entry.id)
                val name = requireNotNull(entry.name)
                val nameKey = normalizeName(name)
                if (id in occupiedIds || nameKey in occupiedNames) continue
                val exercise = newExercise(entry, name, nameKey, now)
                exercise.secondaryMusclesJson = json.encodeToString(entry.secondaryMuscles.orEmpty())
                exerciseBox.put(exercise)
                muscleBox.put(newMuscleEntities(exercise, entry, now))
                occupiedIds.add(id)
                occupiedNames.add(nameKey)
            }
            settingsRepository.setStringBlocking(CATALOG_NAMES_V1, "true")
            true
        }
    }

    private fun newExercise(entry: ExerciseSeedEntry, name: String, normalizedName: String, now: Long): ExerciseEntity =
        ExerciseEntity().apply {
            uid = entry.id?.takeIf { it.isNotBlank() } ?: uid
            this.name = name
            this.normalizedName = normalizedName
            primaryMuscle = toTitleCase(entry.primaryMuscle ?: entry.primaryMuscles?.firstOrNull() ?: "Other")
            equipment = normalizeEquipment(entry.equipment)
            category = normalizeCategory(entry)
            isCustom = false
            source = "built_in"
            notes = entry.notes?.toString() ?: ""
            createdAt = now
            updatedAt = now
            equipmentDetail = entry.equipmentDetail
            apparatusJson = entry.apparatus?.let { json.encodeToString(it) }
            trackingType = ExerciseTrackingTypeNormalizer.normalize(
                name = name,
                category = category,
                equipment = equipment,
                explicitTrackingType = entry.trackingType,
            )
            isBodyweight = entry.isBodyweight == true
            requiresExternalLoad = entry.requiresExternalLoad == true
            movementPattern = entry.movementPattern
            difficulty = entry.difficulty
            aliasesJson = entry.aliases?.let { json.encodeToString(it) }
            sourceTagsJson = entry.sourceTags?.let { json.encodeToString(it) }
        }

    private fun newMuscleEntities(
        exercise: ExerciseEntity,
        entry: ExerciseSeedEntry,
        now: Long,
    ): List<ExerciseMuscleEntity> = buildMuscleRows(entry).map { row ->
        ExerciseMuscleEntity().apply {
            this.exercise.target = exercise
            exerciseUid = exercise.uid
            muscle = row.muscle
            role = row.role
            contributionFraction = row.contribution
            createdAt = now
            updatedAt = now
        }
    }

    private fun loadPayload(): ExerciseSeedPayload {
        return json.decodeFromString(ExerciseSeedPayload.serializer(), readAsset("exerciseLibrary.json"))
    }

    private fun repairExerciseTrackingTypes(): Int {
        val changed = exerciseBox.all.mapNotNull { exercise ->
            val normalized = ExerciseTrackingTypeNormalizer.normalize(
                name = exercise.name,
                category = exercise.category,
                equipment = exercise.equipment,
                explicitTrackingType = exercise.trackingType,
            )
            if (exercise.trackingType == normalized) null else {
                exercise.trackingType = normalized
                exercise.updatedAt = System.currentTimeMillis()
                exercise
            }
        }
        if (changed.isNotEmpty()) changed.chunked(BATCH_SIZE).forEach { exerciseBox.put(it) }
        return changed.size
    }

    private data class MuscleSeedRow(val muscle: String, val role: String, val contribution: Double)

    private fun buildMuscleRows(exercise: ExerciseSeedEntry): List<MuscleSeedRow> {
        val primary = (exercise.primaryMuscles?.filter { it.isNotBlank() }
            ?: listOfNotNull(exercise.primaryMuscle?.takeIf { it.isNotBlank() }))
        val secondary = exercise.secondaryMuscles?.filter { it.isNotBlank() }.orEmpty()
        if (primary.isEmpty() && secondary.isEmpty()) return emptyList()
        if (secondary.isEmpty()) {
            val each = 1.0 / max(primary.size, 1)
            return primary.map { MuscleSeedRow(toTitleCase(it), "primary", each) }
        }
        val primaryWeight = 0.7 / max(primary.size, 1)
        val secondaryWeight = 0.3 / max(secondary.size, 1)
        return primary.map { MuscleSeedRow(toTitleCase(it), "primary", primaryWeight) } +
            secondary.map { MuscleSeedRow(toTitleCase(it), "secondary", secondaryWeight) }
    }

    private fun toTitleCase(value: String?): String = value.orEmpty()
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.lowercase(Locale.ROOT).replaceFirstChar { ch -> ch.titlecase(Locale.ROOT) }
        }

    // Uses the String overload of normalizeExerciseNameKey (underscores format, from ExerciseUiFilters)
    // so that stored normalizedName values are consistent with what createCustomExercise stores
    // and what the duplicate-name guard queries.
    private fun normalizeName(value: String?): String = normalizeExerciseNameKey(value.orEmpty().trim())

    private fun normalizeEquipment(value: String?): String {
        val raw = value.orEmpty().trim()
        return if (raw.isBlank()) "Other" else toTitleCase(raw)
    }

    private fun normalizeCategory(exercise: ExerciseSeedEntry): String {
        val fromCategory = exercise.category.orEmpty().lowercase(Locale.ROOT)
        return when {
            fromCategory.contains("cardio") || fromCategory.contains("conditioning") -> "cardio"
            fromCategory.contains("stretch") || fromCategory.contains("mobility") -> "mobility"
            else -> "strength"
        }
    }

    companion object {
        private const val BATCH_SIZE = 150
        private const val CATALOG_NAMES_V1 = "exercise_catalog_names_v1"
    }
}

@Serializable
private data class CatalogNameUpdate(
    val aliases: List<CatalogAlias>,
    val additions: List<ExerciseSeedEntry>,
)

@Serializable
private data class CatalogAlias(val id: String, val name: String, val alias: String)
