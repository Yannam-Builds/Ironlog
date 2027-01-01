package com.ironlog.app.ui.screens.history

import com.ironlog.app.ui.model.*
import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.util.convertUnitToKg
import kotlinx.serialization.Serializable
import java.time.*

@Serializable
internal data class CompletedWorkoutEditDraft(val entry: HistoryEntry, val fields: Map<String, String> = emptyMap())

/** Sparse raw edits retain invalid drafts, exact untouched values and all frozen exercise metadata. */
internal fun CompletedWorkoutEditDraft.validated(original: HistoryEntry, unit: String, now: Instant, zone: ZoneId): HistoryEntry {
    fun number(key: String, fallback: Double, positive: Boolean = false): Double = fields[key]?.trim()?.replace(',', '.')?.toDoubleOrNull()
        .let { parsed -> if (key !in fields) fallback else requireNotNull(parsed) { "Enter a valid number for $key." } }
        .also { if (key in fields) require(it.isFinite() && if (positive) it > 0 else it >= 0) { "Invalid value for $key." } }
    fun optional(key: String, fallback: Double?, max: Double): Double? {
        if (key !in fields) return fallback
        return fields[key]?.trim()?.takeIf { it.isNotEmpty() }?.replace(',', '.')?.toDoubleOrNull()
            .also { require(fields[key].isNullOrBlank() || it != null && it.isFinite() && it in 0.0..max) { "Review $key." } }
    }
    val originalStart = requireNotNull(parseHistoryInstant(original.date)) { "The original timestamp is invalid." }
    val local = originalStart.atZone(zone)
    val started = if ("date" !in fields && "time" !in fields && "offset" !in fields) originalStart else {
        val dateTime = LocalDateTime.of(LocalDate.parse(fields["date"] ?: local.toLocalDate().toString()),
            LocalTime.parse(fields["time"] ?: local.toLocalTime().toString()))
        val offsets = zone.rules.getValidOffsets(dateTime)
        require(offsets.isNotEmpty()) { "This local time does not exist because the clocks change." }
        val offset = fields["offset"]?.toIntOrNull()?.let(ZoneOffset::ofTotalSeconds)
            ?: local.offset.takeIf { it in offsets } ?: offsets.singleOrNull()
        require(offset in offsets) { "Choose the UTC offset for this repeated local time." }
        dateTime.toInstant(offset)
    }
    val duration = if ("duration" in fields) requireNotNull(fields["duration"]?.toIntOrNull()) { "Enter whole seconds." } else entry.duration
    require(duration >= 0 && !started.plusSeconds(duration.toLong()).isAfter(now)) { "The workout must finish before now; duration must be nonnegative." }
    val rating = optional("rating", entry.rating, 5.0)
    require(rating == null || rating >= 1.0) { "Rating must be 1–5." }
    val seen = mutableSetOf<String>()
    val rows = entry.exercises.map { exercise ->
        require(exercise.id.isNotBlank() && seen.add(exercise.id)) { "Duplicate exercise row." }
        exercise.copy(sets = exercise.sets.map { set ->
            require(set.id.isNotBlank() && seen.add(set.id)) { "Duplicate set identity." }
            val prefix = set.id
            val isNew = original.exercises.none { row -> row.sets.any { it.id == set.id } }
            val rawLoad = fields["$prefix:weight"]
            val load = if (rawLoad == null) set.weight else {
                val display = number("$prefix:weight", set.weight)
                if (exercise.trackingType == "duration_distance") display else convertUnitToKg(display, unit, 9)
            }
            val type = fields["$prefix:type"] ?: set.type
            val rest = if ("$prefix:rest" in fields) requireNotNull(fields["$prefix:rest"]?.toIntOrNull()) { "Rest needs whole seconds." } else set.restSeconds
            if (isNew || "$prefix:rest" in fields) require(rest >= 0) { "Rest must be nonnegative." }
            if (isNew) require(number("$prefix:reps", set.reps) > 0) { "New sets need positive reps or seconds." }
            set.copy(weight = load, reps = number("$prefix:reps", set.reps, positive = true),
                rpe = optional("$prefix:rpe", set.rpe, 10.0), rir = optional("$prefix:rir", set.rir, 10.0), restSeconds = rest,
                type = type, isWarmup = if (type == set.type) set.isWarmup else type == "warmup",
                isDropset = if (type == set.type) set.isDropset else type == "drop",
                isAmrap = if (type == set.type) set.isAmrap else type == "amrap",
                toFailure = if (type == set.type) set.toFailure else type == "failure")
        })
    }
    return entry.copy(date = if (started == originalStart) original.date else started.toString(), duration = duration, rating = rating,
        exercises = rows, imported = original.imported, planDayUid = original.planDayUid)
}
