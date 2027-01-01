package com.ironlog.app.domain.intelligence

import java.time.LocalDate

data class TrainingScheduleDay(
    val isTrainingDay: Boolean,
    val futureTrainingDays: Int,
    val catchUpNeeded: Boolean,
    val shouldPrompt: Boolean,
)

/** Shared calendar policy for reminders and widgets; a protected training day is one opportunity. */
object TrainingSchedulePolicy {
    const val DEFAULT_REMINDER_MINUTES = 8 * 60

    fun reminderMinutes(value: Double?): Int = value
        ?.takeIf { it.isFinite() && it >= 0.0 && it < 1440.0 }
        ?.toInt() ?: DEFAULT_REMINDER_MINUTES

    fun day(date: LocalDate, selectedDayIndices: Set<Int>, remainingSessions: Int): TrainingScheduleDay {
        val selected = TrainingDayPreferences.normalize(selectedDayIndices, 3)
        val todayIndex = date.dayOfWeek.value - 1
        val futureDays = selected.count { it > todayIndex }
        val scheduled = todayIndex in selected
        val remaining = remainingSessions.coerceAtLeast(0)
        val catchUp = remaining > futureDays
        return TrainingScheduleDay(scheduled, futureDays, catchUp, remaining > 0 && (scheduled || catchUp))
    }
}
