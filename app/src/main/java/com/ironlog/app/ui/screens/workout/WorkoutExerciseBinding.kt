package com.ironlog.app.ui.screens.workout

internal data class WorkoutExerciseBinding(
    val workoutExerciseId: String,
    val exerciseId: String,
    val orderIndex: Int,
)

internal fun buildWorkoutExerciseIndexMap(
    exerciseIdsInUiOrder: List<String>,
    workoutExerciseRows: List<WorkoutExerciseBinding>,
    displayOrder: List<Int> = emptyList(),
): Map<Int, String> {
    if (exerciseIdsInUiOrder.isEmpty() || workoutExerciseRows.isEmpty()) return emptyMap()

    val orderedRows = workoutExerciseRows.sortedBy { it.orderIndex }
    // Bind duplicates in saved display order. Reserve exact matches before legacy fallbacks.
    val order = displayOrder.takeIf { it.sorted() == exerciseIdsInUiOrder.indices.toList() }
        ?: exerciseIdsInUiOrder.indices.toList()
    val available = orderedRows.distinctBy { it.workoutExerciseId }.toMutableList()
    val result = mutableMapOf<Int, String>()
    for (index in order) {
        val match = available.indexOfFirst { it.exerciseId == exerciseIdsInUiOrder[index] }
        if (match >= 0) result[index] = available.removeAt(match).workoutExerciseId
    }
    order.filterNot(result::containsKey).zip(available).forEach { (index, row) ->
        result[index] = row.workoutExerciseId
    }
    return result
}

