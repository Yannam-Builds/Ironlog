package com.ironlog.app.ui.screens.workout

import com.ironlog.app.domain.training.PersonalRecordKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class WorkoutPrBanner(private val scope: CoroutineScope) {
    private val current = MutableStateFlow<String?>(null)
    val message = current.asStateFlow()
    private var dismissal: Job? = null

    fun show(text: String) {
        dismissal?.cancel()
        current.value = text
        dismissal = scope.launch { delay(4000); current.value = null }
    }

    fun clear() {
        dismissal?.cancel()
        current.value = null
    }
}

internal fun recordTitle(kind: PersonalRecordKind): String = when (kind) {
    PersonalRecordKind.ESTIMATED_ONE_RM -> "Est. 1RM"
    PersonalRecordKind.HEAVIEST_LOAD -> "Max weight"
    PersonalRecordKind.MOST_REPS -> "Most reps"
    PersonalRecordKind.LEAST_ASSISTANCE -> "Least assistance"
    PersonalRecordKind.LONGEST_DURATION -> "Longest duration"
    PersonalRecordKind.FARTHEST_DISTANCE -> "Farthest distance"
}
