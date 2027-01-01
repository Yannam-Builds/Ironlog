package com.ironlog.app.data.export

import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.util.convertUnitToKg
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A parsed row uses the same canonical values as SetInput: kg, or km for timed distance. */
data class WorkoutCsvRow(
    val startedAt: Long, val workoutName: String, val exerciseName: String,
    val exerciseId: String?, val exerciseRowKey: String?, val sourceWorkoutId: String?,
    val weight: Double, val reps: Double, val type: String, val trackingType: String?,
    val durationSeconds: Int, val rpe: Double?, val rir: Double?, val restSeconds: Int,
    val note: String?, val exerciseNote: String?, val workoutNote: String?,
) {
    val sessionKey: String get() = "$sourceWorkoutId|$startedAt|$workoutName"
}

data class ParsedWorkoutCsv(val rows: List<WorkoutCsvRow>)

/** Shared preview/import/export contract. Validation completes before the caller writes anything. */
object WorkoutCsvCodec {
    const val MAX_BYTES = 25 * 1024 * 1024
    private fun key(value: String) = value.trim().removePrefix("\uFEFF").lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")

    fun parse(text: String, fallbackWeightUnit: String = "kg"): ParsedWorkoutCsv {
        require(fallbackWeightUnit in setOf("kg", "lbs")) { "Choose kg or lbs for unlabelled weights." }
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "CSV exceeds the 25 MB limit." }
        val records = records(text)
        require(records.isNotEmpty()) { "The CSV is empty." }
        val headers = records.first().map(::key)
        require(headers.distinct().size == headers.size) { "CSV contains duplicate column headers." }
        fun index(vararg names: String) = names.firstNotNullOfOrNull { name -> headers.indexOf(key(name)).takeIf { it >= 0 } } ?: -1
        fun uniqueIndex(label: String, vararg names: String): Int {
            val aliases = names.map(::key).toSet()
            val columns = headers.indices.filter { headers[it] in aliases }
            require(columns.size <= 1) { "CSV contains ambiguous $label columns; keep one $label column." }
            return columns.singleOrNull() ?: -1
        }
        val date = uniqueIndex("start date", "date", "start_time", "start", "started_at")
        val exercise = uniqueIndex("exercise name", "exercise_name", "exercise_title", "exercise")
            .takeIf { it >= 0 } ?: index("exercise_uid")
        val workout = index("workout_name", "workout", "title")
        val loadHeaders = setOf("weight_kg", "weight_lbs", "weight_lb", "weight", "kg", "lbs").map(::key).toSet()
        val loadColumns = headers.indices.filter { headers[it] in loadHeaders }
        require(loadColumns.size <= 1) { "CSV contains ambiguous weight columns; keep one weight column with its source unit." }
        val load = loadColumns.singleOrNull() ?: -1
        val reps = index("reps", "rep")
        val seconds = index("seconds", "duration_seconds")
        val distance = uniqueIndex("distance", "distance_km", "distance_miles", "distance")
        val tracking = index("tracking_type")
        require(date >= 0 && exercise >= 0 && (reps >= 0 || seconds >= 0)) {
            "CSV needs date/start_time, exercise_name/exercise_title and reps/seconds columns."
        }
        val end = index("end_time", "end", "completed_at")
        val duration = index("workout_duration_seconds", "workout_duration", "duration")
        val type = index("set_type", "type")
        val effort = index("rpe"); val reserve = index("rir")
        val note = index("set_notes", "notes"); val exerciseNote = index("exercise_notes")
        val workoutNote = index("workout_notes", "description")
        val exerciseId = index("exercise_id", "exercise_uid"); val rowId = index("exercise_row_id")
        val workoutId = index("workout_id"); val rest = index("rest_seconds", "rest")
        val unit = if (load >= 0 && ("lbs" in headers[load] || headers[load].endsWith("lb"))) "lbs"
            else if (load >= 0 && "kg" in headers[load]) "kg" else fallbackWeightUnit
        val parsed = records.drop(1).mapIndexed { rowIndex, cells ->
            val rowNumber = rowIndex + 2
            require(cells.size == headers.size) { "CSV row $rowNumber has ${cells.size} columns; expected ${headers.size}." }
            fun cell(index: Int) = cells.getOrNull(index).orEmpty()
            fun optional(index: Int) = cell(index).takeIf { it.isNotBlank() }
            fun number(index: Int, label: String, default: Double? = null): Double {
                val raw = cell(index).trim()
                val value = if (raw.isEmpty()) default else raw.toDoubleOrNull()
                require(value != null && value.isFinite() && value >= 0.0) { "Invalid $label in CSV row $rowNumber." }
                return value
            }
            val at = parseDate(cell(date)) ?: throw IllegalArgumentException("Invalid date in CSV row $rowNumber.")
            val name = cell(exercise).trim()
            require(name.isNotBlank()) { "Missing exercise in CSV row $rowNumber." }
            val sourceWeight = number(load, "weight", 0.0)
            val sourceSeconds = number(seconds, "seconds", 0.0)
            val sourceDistance = number(distance, "distance", 0.0)
            val mode = optional(tracking)?.trim()?.lowercase(Locale.ROOT)
                ?: if (sourceSeconds > 0.0) when {
                    sourceDistance > 0.0 -> "duration_distance"
                    sourceWeight > 0.0 -> "duration_weight"
                    else -> "duration"
                } else if (cell(reps).isNotBlank()) "weight_reps" else null
            val timed = mode?.startsWith("duration") == true || mode == "weight_duration"
            val repetitions = if (timed && cell(seconds).isNotBlank()) number(seconds, "seconds") else number(reps, "reps")
            require(repetitions > 0.0) { "Reps or seconds must be positive in CSV row $rowNumber." }
            val weight = when {
                mode == "duration_distance" && cell(distance).isNotBlank() -> sourceDistance *
                    if ("mile" in headers[distance]) 1.609344 else 1.0
                mode == "duration_distance" -> sourceWeight
                unit == "lbs" -> convertUnitToKg(sourceWeight, unit, 3)
                else -> sourceWeight
            }
            require(weight.isFinite()) { "Converted weight or distance is too large in CSV row $rowNumber." }
            fun effortValue(index: Int, max: Double) = optional(index)?.let {
                number(index, "effort").also { value -> require(value <= max) { "Effort exceeds $max in CSV row $rowNumber." } }
            }
            val durationSeconds = if (cell(duration).isNotBlank()) parseDuration(cell(duration))
                else optional(end)?.let { until ->
                    val endAt = parseDate(until) ?: throw IllegalArgumentException("Invalid end time in CSV row $rowNumber.")
                    require(endAt >= at) { "End time precedes start in CSV row $rowNumber." }
                    ((endAt - at) / 1000).also { require(it <= Int.MAX_VALUE) }.toInt()
                } ?: 0
            val setType = when (key(cell(type))) {
                "w", "warmup" -> "warmup"
                "d", "drop", "dropset" -> "drop"
                "f", "failure" -> "failure"
                "amrap" -> "amrap"
                "", "normal", "n" -> "normal"
                else -> throw IllegalArgumentException("Unsupported set type in CSV row $rowNumber.")
            }
            WorkoutCsvRow(at, cell(workout).trim().ifBlank { "Imported Workout" }, name,
                optional(exerciseId), optional(rowId), optional(workoutId), weight, repetitions, setType, mode,
                durationSeconds, effortValue(effort, 10.0), effortValue(reserve, 10.0),
                number(rest, "rest", 0.0).also { require(it <= 86400) }.toInt(), optional(note), optional(exerciseNote), optional(workoutNote))
        }
        return ParsedWorkoutCsv(parsed)
    }

    fun encode(history: List<HistoryEntry>): String {
        val header = listOf("date", "workout_name", "exercise_name", "set", "weight_kg", "reps", "type", "rpe", "rir",
            "notes", "exercise_notes", "workout_notes", "workout_duration_seconds", "tracking_type", "exercise_id", "workout_id", "exercise_row_id", "rest_seconds")
        return buildString {
            appendLine(header.joinToString(","))
            history.forEach { workout -> workout.exercises.forEach { exercise -> exercise.sets.forEachIndexed { index, set ->
                appendLine(listOf(workout.date, workout.name, exercise.name, index + 1, set.weight, set.reps, set.type, set.rpe, set.rir,
                    set.note, exercise.note, workout.summaryText, workout.duration, exercise.trackingType, exercise.exerciseId,
                    workout.id, exercise.id, set.restSeconds).joinToString(",") { escape(it?.toString().orEmpty()) })
            } } }
        }
    }

    private fun escape(value: String): String = if (value.any { it in ",\"\r\n" }) "\"${value.replace("\"", "\"\"")}\"" else value

    private fun parseDate(raw: String): Long? {
        val value = raw.trim()
        value.toLongOrNull()?.let { return it.takeIf { epoch -> epoch >= 0 } }
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()?.let { return it }
        runCatching { LocalDate.parse(value).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
        val patterns = listOf(DateTimeFormatter.ISO_LOCAL_DATE_TIME) + listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "d MMM yyyy HH:mm", "d MMM yyyy, HH:mm")
            .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }
        return patterns.firstNotNullOfOrNull { pattern ->
            runCatching { LocalDateTime.parse(value, pattern).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
        }
    }

    private fun parseDuration(raw: String): Int {
        val value = raw.trim()
        val seconds = value.toDoubleOrNull() ?: when {
            Regex("\\d+:\\d{2}(:\\d{2})?").matches(value) -> value.split(':').fold(0.0) { total, part -> total * 60 + part.toDouble() }
            Regex("(?i)(?:\\d+h\\s*)?(?:\\d+m\\s*)?(?:\\d+s)?").matches(value) -> Regex("(\\d+)([hms])", RegexOption.IGNORE_CASE)
                .findAll(value).sumOf { match -> match.groupValues[1].toDouble() * when (match.groupValues[2].lowercase()) { "h" -> 3600; "m" -> 60; else -> 1 } }
            else -> throw IllegalArgumentException("Invalid workout duration.")
        }
        require(seconds.isFinite() && seconds in 0.0..Int.MAX_VALUE.toDouble()) { "Invalid workout duration." }
        return seconds.toInt()
    }

    private fun records(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>(); val row = mutableListOf<String>(); val cell = StringBuilder()
        var quoted = false; var index = 0
        fun finishRow() {
            row += cell.toString(); cell.clear()
            if (row.any { it.isNotBlank() }) rows += row.toList()
            row.clear(); require(rows.size <= 250_001) { "CSV exceeds 250,000 data rows." }
        }
        while (index < text.length) {
            val char = text[index]
            when {
                char == '"' && quoted && text.getOrNull(index + 1) == '"' -> { cell.append('"'); index++ }
                char == '"' -> { require(quoted || cell.isEmpty()) { "Unexpected quote in CSV field." }; quoted = !quoted }
                char == ',' && !quoted -> { row += cell.toString(); cell.clear() }
                (char == '\n' || char == '\r') && !quoted -> { finishRow(); if (char == '\r' && text.getOrNull(index + 1) == '\n') index++ }
                else -> cell.append(char)
            }
            index++
        }
        require(!quoted) { "CSV has an unclosed quoted field." }
        if (cell.isNotEmpty() || row.isNotEmpty()) finishRow()
        return rows
    }
}
