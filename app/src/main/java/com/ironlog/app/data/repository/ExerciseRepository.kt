package com.ironlog.app.data.repository

import android.content.Context
import com.ironlog.app.util.ExerciseTrackingTypeNormalizer
import com.ironlog.app.data.model.CreateExerciseInput
import com.ironlog.app.data.model.ExerciseFilters
import com.ironlog.app.data.model.LegacyExerciseShape
import com.ironlog.app.data.model.UpdateExerciseInput
import com.ironlog.app.data.objectbox.ExerciseEntity
import com.ironlog.app.data.objectbox.ExerciseEntity_
import com.ironlog.app.data.objectbox.ExerciseMuscleEntity
import com.ironlog.app.data.objectbox.ExerciseMuscleEntity_
import com.ironlog.app.data.objectbox.ObjectBox
import com.ironlog.app.data.objectbox.PlanExerciseEntity
import com.ironlog.app.data.objectbox.PlanExerciseEntity_
import com.ironlog.app.data.objectbox.WorkoutExerciseEntity
import com.ironlog.app.data.objectbox.WorkoutExerciseEntity_
import com.ironlog.app.data.seed.ExerciseSeed
import com.ironlog.app.domain.intelligence.SubstitutionEngine
import com.ironlog.app.util.normalizeExerciseName
import com.ironlog.app.util.decodeExerciseAliases
import com.ironlog.app.util.normalizeExerciseNameKey
import com.ironlog.app.util.requireNonEmpty
import com.ironlog.app.util.validateContributionFraction
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class ExerciseRepository(
    private val context: Context? = null,
    private val boxStore: io.objectbox.BoxStore? = null,
) {
    private val store get() = boxStore ?: ObjectBox.store
    private val exercisesBox get() = store.boxFor(ExerciseEntity::class.java)
    private val musclesBox get() = store.boxFor(ExerciseMuscleEntity::class.java)

    suspend fun seedExercisesIfNeeded(): ExerciseSeed.SeedResult {
        val ctx = context ?: error("Context is required to seed exerciseLibrary.json")
        return ExerciseSeed(ctx).seedExercisesIfNeeded()
    }

    suspend fun backfillExerciseMusclesIfNeeded(): ExerciseSeed.BackfillResult {
        val ctx = context ?: error("Context is required to backfill exercise muscles")
        return ExerciseSeed(ctx).backfillExerciseMusclesIfNeeded()
    }

    suspend fun applyBundledCatalogUpdates() {
        val ctx = context ?: error("Context is required to apply exercise catalog updates")
        if (ExerciseSeed(ctx).applyCatalogNameUpdate()) {
            withContext(Dispatchers.IO) { catalogMarkdownFile(ctx).delete() }
        }
    }

    private fun getExercisesFlow(filters: ExerciseFilters = ExerciseFilters()): Flow<List<ExerciseEntity>> =
        observeQuery { exercisesBox.query().build() }.map { rows -> filterRows(rows, filters) }

    suspend fun getExercisesSnapshot(filters: ExerciseFilters = ExerciseFilters()): List<LegacyExerciseShape> =
        withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
            // Complete the read on its owning worker before returning detached values.
            // Implicit Box.all readers otherwise outlive short-lived stores on IO threads.
            store.callInReadTx {
                val rows = filterRows(exercisesBox.all, filters.copy(primaryMuscle = null))
                val musclesByExercise = musclesBox.all.groupBy { it.exerciseUid }
                rows.map { row -> mapExerciseRowToLegacyShape(row, musclesByExercise[row.uid].orEmpty()) }
                    .filter { exercise ->
                        val muscle = filters.primaryMuscle
                        muscle.isNullOrBlank() || muscle == "all" || exercise.primaryMuscles.any { it.equals(muscle, true) }
                    }
            }
        }

    internal suspend fun getEntitySnapshot(filters: ExerciseFilters = ExerciseFilters()): List<ExerciseEntity> =
        withContext(com.ironlog.app.data.objectbox.DatabaseIo) { store.callInReadTx { filterRows(exercisesBox.all, filters) } }

    suspend fun getCompactCatalogMarkdown(): String = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        val canonical = context?.let { catalogMarkdownFile(it) }
        if (canonical != null && canonical.exists()) {
            return@withContext canonical.readText()
        }
        val rows = store.callInReadTx { filterRows(exercisesBox.all, ExerciseFilters()).map { mapExerciseRowToLegacyShape(it) } }
        val generated = buildCompactCatalogMarkdown(rows)
        canonical?.let {
            it.parentFile?.mkdirs()
            it.writeText(generated)
        }
        generated
    }

    fun searchExercisesFlow(query: String?, filters: ExerciseFilters = ExerciseFilters()): Flow<List<ExerciseEntity>> {
        val normalized = normalizeExerciseNameKey(query.orEmpty())
        return kotlinx.coroutines.flow.flow {
            getExercisesFlow(filters).collect { rows ->
                emit(if (normalized.isBlank()) rows else rows.filter {
                    it.normalizedName.contains(normalized) ||
                        decodeExerciseAliases(it.aliasesJson).any { alias ->
                            normalizeExerciseNameKey(alias).contains(normalized)
                        }
                })
            }
        }
    }

    suspend fun createCustomExercise(input: CreateExerciseInput): ExerciseEntity = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        val name = normalizeExerciseName(input.name)
        requireNonEmpty(name, "name")
        requireNonEmpty(input.primaryMuscle, "primary_muscle")
        requireNonEmpty(input.equipment, "equipment")
        requireNonEmpty(input.category, "category")
        val normalized = normalizeExerciseNameKey(name)
        val duplicate = exercisesBox.query(ExerciseEntity_.normalizedName.equal(normalized)).build().use { it.find() }
        if (duplicate.isNotEmpty()) error("Exercise with this name already exists.")

        // Validate every child before the parent is written so a bad contribution cannot leave
        // behind a partially-created exercise.
        input.muscles.orEmpty().forEach { validateContributionFraction(it.contribution_fraction) }

        val now = System.currentTimeMillis()
        val created = ExerciseEntity().apply {
            this.name = name
            normalizedName = normalized
            primaryMuscle = input.primaryMuscle!!
            equipment = input.equipment!!
            category = input.category!!
            isCustom = true
            source = "user_custom"
            notes = input.notes?.toString() ?: ""
            createdAt = now
            updatedAt = now
            isBodyweight = input.isBodyweight ?: (input.trackingType == "bodyweight" || equipment.lowercase() == "bodyweight")
            trackingType = customTrackingType(input.trackingType, name, category, equipment)
            movementPattern = input.movementPattern
            difficulty = input.difficulty
            secondaryMusclesJson = input.secondaryMuscles?.let { org.json.JSONArray(it).toString() }
        }
        store.runInTx {
            exercisesBox.put(created)
            val muscleCreates = input.muscles.orEmpty().map { m ->
                ExerciseMuscleEntity().apply {
                    exercise.target = created
                    exerciseUid = created.uid
                    muscle = m.muscle.orEmpty().trim()
                    role = (m.role ?: "secondary").trim()
                    contributionFraction = m.contribution_fraction ?: 0.0
                    createdAt = now
                    updatedAt = now
                }
            }
            if (muscleCreates.isNotEmpty()) musclesBox.put(muscleCreates)
        }
        syncCompactCatalogMarkdown()
        created
    }

    /** Updates the catalog only; workout rows retain their frozen exercise snapshots. */
    suspend fun updateCustomExercise(id: String, input: CreateExerciseInput): ExerciseEntity = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        val name = normalizeExerciseName(input.name)
        requireNonEmpty(name, "name")
        requireNonEmpty(input.primaryMuscle, "primary_muscle")
        requireNonEmpty(input.equipment, "equipment")
        val normalized = normalizeExerciseNameKey(name)
        val updated = store.callInTx<ExerciseEntity> {
            val exercise = findExerciseByUidOrThrow(id)
            check(exercise.isCustom) { "Only custom exercises can be edited." }
            val duplicate = exercisesBox.query(ExerciseEntity_.normalizedName.equal(normalized)).build().use { it.find() }
            check(duplicate.none { it.uid != id }) { "Exercise with this name already exists." }
            // Legacy completed links without snapshots must retain the pre-edit catalog facts.
            val linksBox = store.boxFor(com.ironlog.app.data.objectbox.WorkoutExerciseEntity::class.java)
            val workoutBox = store.boxFor(com.ironlog.app.data.objectbox.WorkoutEntity::class.java)
            val candidates = linksBox.query(com.ironlog.app.data.objectbox.WorkoutExerciseEntity_.exerciseUid.equal(id))
                .build().use { it.find() }.filter { it.exerciseSnapshotJson.isNullOrBlank() }
            val parentUids = candidates.map { it.workoutUid }.distinct().toTypedArray()
            val completedIds = if (parentUids.isEmpty()) emptySet() else workoutBox.query(
                com.ironlog.app.data.objectbox.WorkoutEntity_.uid.oneOf(parentUids)
                    .and(com.ironlog.app.data.objectbox.WorkoutEntity_.status.equal("completed")))
                .build().use { it.find() }.map { it.uid }.toSet()
            val historicalLinks = candidates.filter { it.workoutUid in completedIds }
            if (historicalLinks.isNotEmpty()) {
                val oldMuscles = musclesBox.query(ExerciseMuscleEntity_.exerciseUid.equal(id)).build().use { it.find() }
                val frozen = com.ironlog.app.data.history.HistoricalExerciseSnapshotCodec.encode(
                    com.ironlog.app.data.history.captureHistoricalExerciseSnapshot(exercise, oldMuscles,
                        com.ironlog.app.data.history.HistoricalExerciseSnapshotOverride(primaryMuscles = oldMuscles.filter { it.role.equals("primary", true) }.map { it.muscle }.filter { it.isNotBlank() }.distinct())))
                historicalLinks.forEach { it.exerciseSnapshotJson = frozen }
                linksBox.put(historicalLinks)
            }
            val newSecondary = input.secondaryMuscles.orEmpty().filter { !it.equals(input.primaryMuscle, ignoreCase = true) }.distinct()
            val newSecondaryJson = org.json.JSONArray(newSecondary).toString()
            if (!exercise.primaryMuscle.equals(input.primaryMuscle, ignoreCase = true) ||
                mapExerciseRowToLegacyShape(exercise).secondaryMuscles.toSet() != newSecondary.toSet()) {
                // Old relation weights describe the old anatomy. Future sessions use the edited
                // muscle metadata; existing sessions already own frozen snapshots.
                val previousMuscles = musclesBox.query(ExerciseMuscleEntity_.exerciseUid.equal(id)).build().use { it.find() }
                musclesBox.remove(previousMuscles)
            }
            exercise.name = name
            exercise.normalizedName = normalized
            exercise.primaryMuscle = input.primaryMuscle!!
            exercise.equipment = input.equipment!!
            exercise.isBodyweight = input.isBodyweight ?: (input.trackingType == "bodyweight" || exercise.equipment.equals("bodyweight", ignoreCase = true))
            exercise.trackingType = customTrackingType(input.trackingType, name, exercise.category, exercise.equipment)
            exercise.movementPattern = input.movementPattern
            exercise.difficulty = input.difficulty
            exercise.secondaryMusclesJson = newSecondaryJson
            exercise.updatedAt = System.currentTimeMillis()
            exercisesBox.put(exercise)
            exercise
        }
        syncCompactCatalogMarkdown()
        updated
    }

    suspend fun updateExercise(id: String, input: UpdateExerciseInput): ExerciseEntity = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        requireNonEmpty(id, "id")
        val exercise = findExerciseByUidOrThrow(id)
        val now = System.currentTimeMillis()
        if (!input.name.isNullOrEmpty()) {
            val updatedName = normalizeExerciseName(input.name)
            exercise.name = updatedName
            // Use normalizeExerciseName first to get a non-null String, then call the
            // String overload of normalizeExerciseNameKey (underscore format) — consistent
            // with createCustomExercise which also stores in underscore format.
            exercise.normalizedName = normalizeExerciseNameKey(updatedName)
        }
        if (!input.primaryMuscle.isNullOrEmpty()) exercise.primaryMuscle = input.primaryMuscle
        if (!input.equipment.isNullOrEmpty()) exercise.equipment = input.equipment
        if (!input.category.isNullOrEmpty()) exercise.category = input.category
        if (input.notes != null) exercise.notes = input.notes.ifEmpty { "" }
        exercise.updatedAt = now
        exercisesBox.put(exercise)
        syncCompactCatalogMarkdown()
        exercise
    }

    suspend fun deleteCustomExercise(id: String) = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        requireNonEmpty(id, "id")
        store.runInTx {
            val exercise = findExerciseByUidOrThrow(id)
            if (!exercise.isCustom) error("Only custom exercises can be deleted.")
            val planReferences = store.boxFor(PlanExerciseEntity::class.java)
                .query(PlanExerciseEntity_.exerciseUid.equal(id)).build().use { it.count() }
            val workoutReferences = store.boxFor(WorkoutExerciseEntity::class.java)
                .query(WorkoutExerciseEntity_.exerciseUid.equal(id)).build().use { it.count() }
            if (planReferences > 0 || workoutReferences > 0) {
                error("This exercise is used by a plan or workout and cannot be deleted. Edit it instead.")
            }
            val muscles = musclesBox.query(ExerciseMuscleEntity_.exerciseUid.equal(id)).build().use { it.find() }
            musclesBox.remove(muscles)
            exercisesBox.remove(exercise)
        }
        syncCompactCatalogMarkdown()
        Unit
    }

    suspend fun getExerciseById(id: String): ExerciseEntity = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        requireNonEmpty(id, "id")
        findExerciseByUidOrThrow(id)
    }

    suspend fun getExerciseMuscles(exerciseId: String): List<ExerciseMuscleEntity> = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        requireNonEmpty(exerciseId, "exerciseId")
        musclesBox.query(ExerciseMuscleEntity_.exerciseUid.equal(exerciseId)).build().use { it.find() }
    }

    suspend fun buildExerciseAlternatives(exerciseId: String, filters: ExerciseFilters = ExerciseFilters()): SubstitutionEngine.AlternativesResult =
        withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
            requireNonEmpty(exerciseId, "exerciseId")
            val exercises = store.callInReadTx { exercisesBox.all.map { mapExerciseRowToLegacyShape(it) } }
            val target = exercises.find { it.id == exerciseId || it.exerciseId == exerciseId }
                ?: return@withContext SubstitutionEngine.AlternativesResult.EMPTY
            SubstitutionEngine.buildExerciseAlternatives(target, exercises, filters, filters.limit ?: 12)
        }

    internal fun findExerciseByUidOrThrow(uid: String): ExerciseEntity =
        exercisesBox.query(ExerciseEntity_.uid.equal(uid)).build().use { it.findFirst() }
            ?: error("Exercise not found: $uid")

    internal fun findExerciseByName(name: String): ExerciseEntity? =
        exercisesBox.query(ExerciseEntity_.name.equal(name)).build().use { it.findFirst() }

    internal fun mapExerciseRowToLegacyShape(
        row: ExerciseEntity,
        muscles: List<ExerciseMuscleEntity> = emptyList(),
    ): LegacyExerciseShape {
        val primary = muscles.filter { it.role.equals("primary", true) }.map { it.muscle }
            .filter { it.isNotBlank() }.distinct().ifEmpty { listOfNotNull(row.primaryMuscle.takeIf(String::isNotBlank)) }
        val secondary = muscles.filter { it.role.equals("secondary", true) }.map { it.muscle }
            .filter { it.isNotBlank() }.distinct().ifEmpty {
                row.secondaryMusclesJson?.let { json ->
                    runCatching {
                        val arr = org.json.JSONArray(json)
                        (0 until arr.length()).map { arr.getString(it) }
                    }.getOrElse { emptyList() }
                }.orEmpty()
            }.filterNot { name -> primary.any { it.equals(name, true) } }
        val category = row.category.ifBlank { "strength" }
        val trackingType = if (row.isCustom) customTrackingType(row.trackingType, row.name, category, row.equipment)
        else ExerciseTrackingTypeNormalizer.normalize(row.name, category, row.equipment, row.trackingType)
        return LegacyExerciseShape(
            id = row.uid,
            exerciseId = row.uid,
            name = row.name,
            primaryMuscles = primary,
            primaryMuscle = row.primaryMuscle.ifBlank { null },
            secondaryMuscles = secondary,
            equipment = row.equipment.ifBlank { "Other" },
            category = category,
            trackingType = trackingType,
            isCustom = row.isCustom,
            aliases = decodeExerciseAliases(row.aliasesJson),
            isBodyweight = row.isBodyweight || row.equipment.lowercase() == "bodyweight",
            movementPattern = row.movementPattern,
            difficulty = row.difficulty,
            apparatus = row.apparatusJson,
            equipmentDetail = row.equipmentDetail,
            sourceTags = emptyList(),
            notes = row.notes,
        )
    }

    private fun filterRows(rows: List<ExerciseEntity>, filters: ExerciseFilters): List<ExerciseEntity> = rows.filter { row ->
        val primaryOk = filters.primaryMuscle.isNullOrBlank() || filters.primaryMuscle == "all" || row.primaryMuscle == filters.primaryMuscle
        val equipmentOk = filters.equipment.isNullOrBlank() || filters.equipment == "all" || row.equipment == filters.equipment
        val categoryOk = filters.category.isNullOrBlank() || filters.category == "all" || row.category == filters.category
        val customOk = !filters.customOnly || row.isCustom
        primaryOk && equipmentOk && categoryOk && customOk
    }

    private fun syncCompactCatalogMarkdown() {
        val ctx = context ?: return
        val file = catalogMarkdownFile(ctx)
        val rows = store.callInReadTx { filterRows(exercisesBox.all, ExerciseFilters()).map { mapExerciseRowToLegacyShape(it) } }
        file.parentFile?.mkdirs()
        file.writeText(buildCompactCatalogMarkdown(rows))
    }

    private fun catalogMarkdownFile(ctx: Context): File =
        File(ctx.filesDir, "ai/ironlog_exercise_catalog_compact.md")

    private fun buildCompactCatalogMarkdown(exercises: List<LegacyExerciseShape>): String {
        val header = """
# Ironlog Exercise Catalog (Compact)

Use this catalog as the source of truth for exercise naming and metadata.
Format: `Exercise Name | Primary Muscle | Equipment | Category | Tracking Type | Movement Pattern`
""".trimIndent()
        val lines = exercises
            .sortedBy { it.name.lowercase() }
            .map { ex ->
                val primary = ex.primaryMuscle ?: ex.primaryMuscles.firstOrNull() ?: "Unknown"
                "${ex.name} | $primary | ${ex.equipment} | ${ex.category} | ${ex.trackingType} | ${ex.movementPattern}"
            }
        return buildString {
            appendLine(header)
            appendLine()
            appendLine("```text")
            lines.forEach { appendLine(it) }
            appendLine("```")
        }
    }
}

/** A deliberate custom choice takes precedence over catalog name inference. */
private fun customTrackingType(explicit: String?, name: String, category: String?, equipment: String?): String =
    when (val value = explicit?.trim()?.lowercase(java.util.Locale.ROOT)) {
        "bodyweight" -> "weight_reps"
        "weight_reps", "duration", "duration_distance", "duration_weight" -> value
        else -> ExerciseTrackingTypeNormalizer.normalize(name, category, equipment, explicit)
    }
