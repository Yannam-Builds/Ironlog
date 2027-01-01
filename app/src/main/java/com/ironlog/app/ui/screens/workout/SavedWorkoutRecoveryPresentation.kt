package com.ironlog.app.ui.screens.workout

/** An existing session owns its day; a stale navigation argument must not change its context. */
internal fun restoredWorkoutDayId(requestedDayId: String, storedDayId: String?, hasStoredWorkout: Boolean = false): String =
    storedDayId?.takeIf { it.isNotBlank() } ?: if (hasStoredWorkout) "" else requestedDayId

/** Do not present an empty editable session when durable rows have no safe UI mapping. */
internal fun needsSavedRowsReview(storedDayId: String?, resolvedDayId: String?, storedRowCount: Int,
    draftAddedCount: Int, plansLoading: Boolean): Boolean = !plansLoading && storedRowCount > 0 &&
    resolvedDayId == null && (!storedDayId.isNullOrBlank() || draftAddedCount < storedRowCount)
