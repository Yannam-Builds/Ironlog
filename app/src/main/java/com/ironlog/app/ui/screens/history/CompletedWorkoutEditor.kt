package com.ironlog.app.ui.screens.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.*
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.util.convertKgToUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.time.*
import java.util.UUID

private val EditSaver = Saver<CompletedWorkoutEditDraft, String>(
    save = { historyEditJson.encodeToString(it) }, restore = { runCatching { historyEditJson.decodeFromString<CompletedWorkoutEditDraft>(it) }.getOrNull() })

/** Existing-workout branch of HistoricalWorkoutEditor; no live-session state participates. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompletedWorkoutEditor(original: HistoryEntry, choices: List<HistoricalExerciseChoice>, unit: String,
    onDismiss: () -> Unit, onSave: suspend (HistoryEntry) -> Unit, onDelete: suspend () -> Unit) {
    val c = useTheme()
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    val local = parseHistoryInstant(original.date)?.atZone(zone)
    var draft by rememberSaveable(original.id, stateSaver = EditSaver) { mutableStateOf(CompletedWorkoutEditDraft(original)) }
    var query by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    fun close() { if (!busy) { if (draft.entry != original || draft.fields.isNotEmpty()) discard = true else onDismiss() } }
    fun row(id: String, update: (HistoryExercise) -> HistoryExercise) {
        draft = draft.copy(entry = draft.entry.copy(exercises = draft.entry.exercises.map { if (it.id == id) update(it) else it }))
    }
    @Composable fun field(label: String, key: String, default: String, numeric: Boolean = true) {
        OutlinedTextField(draft.fields[key] ?: default, { draft = draft.copy(fields = draft.fields + (key to it)) },
            label = { Text(label) }, enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text))
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(c.bg).safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text("Edit completed workout", modifier = Modifier.weight(1f), color = c.text)
                TextButton(onClick = ::close, enabled = !busy) { Text("Close") }
            }
            Text("Changes are saved together. Your original record stays intact until Save.", color = c.subtext)
            OutlinedTextField(draft.entry.name, { draft = draft.copy(entry = draft.entry.copy(name = it)) }, label = { Text("Workout name") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
            field("Date (YYYY-MM-DD)", "date", local?.toLocalDate()?.toString().orEmpty(), false)
            // CLAUDE-PHONE-012: the hint names both formats LocalTime.parse accepts; the prefill always shows seconds
            // (LocalTime.toString drops ":00").
            // Display only: an untouched field still saves the exact original instant below.
            field("Local time (HH:MM or HH:MM:SS)", "time", local?.toLocalTime()?.let(::completedEditTimeText).orEmpty(), false)
            val dateTime = runCatching { LocalDateTime.of(LocalDate.parse(draft.fields["date"] ?: local?.toLocalDate()?.toString()), LocalTime.parse(draft.fields["time"] ?: local?.toLocalTime()?.toString())) }.getOrNull()
            val offsets = dateTime?.let { zone.rules.getValidOffsets(it) }.orEmpty()
            if (offsets.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                offsets.forEach { offset -> FilterChip(selected = (draft.fields["offset"]?.toIntOrNull() ?: local?.offset?.totalSeconds) == offset.totalSeconds,
                    onClick = { draft = draft.copy(fields = draft.fields + ("offset" to offset.totalSeconds.toString())) },
                    enabled = !busy, label = { Text("UTC$offset") }, modifier = Modifier.heightIn(min = 48.dp)) }
            }
            field("Duration (seconds)", "duration", draft.entry.duration.toString())
            field("Rating (1–5, optional)", "rating", draft.entry.rating?.toString().orEmpty())
            OutlinedTextField(draft.entry.summaryText.orEmpty(), { draft = draft.copy(entry = draft.entry.copy(summaryText = it)) }, label = { Text("Workout notes") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
            draft.entry.exercises.forEach { exercise -> key(exercise.id) {
                HorizontalDivider(color = c.cardBorder)
                Text(exercise.name, color = c.text)
                OutlinedTextField(exercise.note.orEmpty(), { value -> row(exercise.id) { it.copy(note = value) } }, label = { Text("Exercise notes") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                exercise.sets.forEachIndexed { index, set -> key(set.id) {
                    Text("Set ${index + 1}", color = c.subtext)
                    val distance = exercise.trackingType == "duration_distance"
                    val timed = exercise.trackingType.orEmpty().contains("duration")
                    // Keep legacy nonzero loads visible, even on a duration-only exercise.
                    if (exercise.trackingType != "duration" || set.weight != 0.0) {
                        field(if (distance) "Distance (km)" else "Load ($unit)", "${set.id}:weight",
                            (if (distance) set.weight else convertKgToUnit(set.weight, unit, 6)).toString())
                    }
                    field(if (timed) "Seconds" else "Reps", "${set.id}:reps", set.reps.toString())
                    field("RPE (optional)", "${set.id}:rpe", set.rpe?.toString().orEmpty())
                    field("RIR (optional)", "${set.id}:rir", set.rir?.toString().orEmpty())
                    field("Rest (seconds)", "${set.id}:rest", set.restSeconds.toString())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("normal", "warmup", "drop", "amrap", "failure").forEach { type ->
                            FilterChip(selected = (draft.fields["${set.id}:type"] ?: set.type) == type,
                                onClick = { draft = draft.copy(fields = draft.fields + ("${set.id}:type" to type)) }, enabled = !busy,
                                label = { Text(type.replaceFirstChar(Char::uppercase)) }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }
                    OutlinedTextField(set.note.orEmpty(), { value -> row(exercise.id) { ex -> ex.copy(sets = ex.sets.map { if (it.id == set.id) it.copy(note = value) else it }) } },
                        label = { Text("Set note") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { row(exercise.id) { ex -> ex.copy(sets = ex.sets.filterNot { it.id == set.id }) } }, enabled = !busy) { Text("Remove set", color = c.danger) }
                } }
                OutlinedButton(onClick = { row(exercise.id) { it.copy(sets = it.sets + HistoryExerciseSet(id = UUID.randomUUID().toString())) } }, enabled = !busy) { Text("Add set") }
                TextButton(onClick = { draft = draft.copy(entry = draft.entry.copy(exercises = draft.entry.exercises.filterNot { it.id == exercise.id })) }, enabled = !busy) { Text("Remove exercise", color = c.danger) }
            } }
            HorizontalDivider(color = c.cardBorder)
            OutlinedTextField(query, { query = it }, label = { Text("Search exercises to add") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
            if (query.isNotBlank()) choices.filter { it.name.contains(query.trim(), true) }.take(30).forEach { choice ->
                TextButton(onClick = {
                    draft = draft.copy(entry = draft.entry.copy(exercises = draft.entry.exercises + HistoryExercise(
                        id = UUID.randomUUID().toString(), exerciseId = choice.id, name = choice.name, trackingType = choice.trackingType,
                        category = choice.category, equipment = choice.equipment, isBodyweight = choice.isBodyweight)))
                    query = ""
                }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(choice.name) }
            }
            error?.let { Text(it, color = c.danger) }
            Button(onClick = {
                val updated = try { draft.validated(original, unit, Instant.now(), zone) } catch (failure: Exception) { error = failure.message ?: "Review the fields."; return@Button }
                busy = true; error = null
                scope.launch {
                    try { onSave(updated) } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: "Could not save. Your draft is intact." }
                    finally { busy = false }
                }
            }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (busy) "Saving…" else "Save changes") }
            TextButton(onClick = { delete = true }, enabled = !busy) { Text("Delete workout", color = c.danger) }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Discard unsaved edits?") },
        text = { Text("Your saved workout is unchanged.") }, confirmButton = { TextButton(onClick = onDismiss) { Text("Discard edits") } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } })
    if (delete) AlertDialog(onDismissRequest = { delete = false }, title = { Text("Delete workout?") }, text = { Text("This removes the saved workout and its sets. This cannot be undone.") },
        confirmButton = { TextButton(onClick = {
            delete = false; busy = true; scope.launch { try { onDelete() } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message ?: "Could not delete." } finally { busy = false } }
        }) { Text("Delete", color = c.danger) } }, dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancel") } })
}

/** HH:MM:SS text for the completed-workout editor; sub-second precision is not shown. */
internal fun completedEditTimeText(time: LocalTime): String = time.withNano(0).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
