package com.ironlog.app.ui.screens.cardio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

internal data class IndoorCardioInput(val durationMs: Long, val distanceMeters: Double?)

internal fun parseIndoorCardioInput(minutes: String, distance: String, unit: CardioDistanceUnit): IndoorCardioInput {
    val duration = minutes.trim().toDoubleOrNull()
    require(duration != null && duration.isFinite() && duration > 0 && duration <= 1440) { "Enter a duration above 0 and up to 1440 minutes." }
    val meters = if (distance.isBlank()) null else {
        val entered = distance.trim().toDoubleOrNull()
        require(entered != null && entered.isFinite() && entered > 0) { "Enter a positive machine distance, or leave it blank." }
        (entered * unit.meters).also { require(it.isFinite()) { "Machine distance is too large." } }
    }
    return IndoorCardioInput((duration * 60000).toLong().also { require(it > 0) { "Duration must be at least one millisecond." } }, meters)
}

/** Reuse an unchanged request clock; corrected duration anchors a fresh completed interval. */
internal fun indoorSubmissionStart(previousStart: Long?, previousDurationMs: Long?, durationMs: Long, nowEpochMs: Long): Long =
    if (previousStart != null && previousDurationMs == durationMs) previousStart else nowEpochMs - durationMs

/** Completed manual evidence; no location permission, live owner or location service is created. */
@Composable
internal fun IndoorCardioDialog(onDismiss: () -> Unit, onSaved: (CardioSport, String) -> Unit) {
    val scope = rememberCoroutineScope()
    val settings = remember { SettingsRepository() }
    val unit by remember { settings.observeCardioDistanceUnit() }.collectAsStateWithLifecycle(CardioDistanceUnit.KILOMETERS)
    val uid by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var sportName by rememberSaveable { mutableStateOf(CardioSport.TREADMILL.name) }
    val sport = CardioSport.valueOf(sportName)
    var minutes by rememberSaveable { mutableStateOf("") }
    var distance by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    // Stable identity keeps retries from creating a second activity after a committed save.
    var submittedStart by rememberSaveable { mutableStateOf<Long?>(null) }
    var submittedDuration by rememberSaveable { mutableStateOf<Long?>(null) }
    fun requestClose() { if (!busy) { if (minutes.isNotBlank() || distance.isNotBlank() || title.isNotBlank() || notes.isNotBlank()) confirmDiscard = true else onDismiss() } }
    AlertDialog(onDismissRequest = ::requestClose, title = { Text("Log indoor cardio") },
        text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Completed machine activity · enter the duration and optional distance shown on the machine. No GPS, measured elevation or route splits.")
            listOf(CardioSport.TREADMILL, CardioSport.STATIONARY_BIKE, CardioSport.ROWER, CardioSport.STAIRMASTER).forEach { mode ->
                com.ironlog.app.ui.components.IronLogFilterChip(selected = sport == mode, onClick = { sportName = mode.name }, enabled = !busy, label = mode.displayName)
            }
            OutlinedTextField(minutes, { minutes = it }, enabled = !busy, label = { Text("Duration (minutes)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(distance, { distance = it }, enabled = !busy, label = { Text("Machine distance (${if (unit == CardioDistanceUnit.KILOMETERS) "km" else "mi"}) · optional") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardioDistanceUnit.entries.forEach { choice -> com.ironlog.app.ui.components.IronLogFilterChip(selected = unit == choice, onClick = {
                    scope.launch { settings.setCardioDistanceUnit(choice) }
                }, enabled = !busy && distance.isBlank(), label = if (choice == CardioDistanceUnit.KILOMETERS) "km" else "miles") }
            }
            OutlinedTextField(title, { if (it.length <= 120) title = it }, enabled = !busy, label = { Text("Title") })
            OutlinedTextField(notes, { if (it.length <= 4000) notes = it }, enabled = !busy, label = { Text("Notes") })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { Button(enabled = !busy, onClick = {
            try {
                val input = parseIndoorCardioInput(minutes, distance, unit)
                val started = indoorSubmissionStart(submittedStart, submittedDuration, input.durationMs, System.currentTimeMillis())
                submittedStart = started
                submittedDuration = input.durationMs
                busy = true
                scope.launch {
                    try {
                        CardioRepository().saveIndoorActivity(uid, sport, started, input.durationMs, input.distanceMeters, title, notes)
                        onSaved(sport, uid)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: "Activity could not save. Try again." }
                    finally { busy = false }
                }
            } catch (failure: IllegalArgumentException) { error = failure.message }
        }) { Text(if (busy) "Saving…" else "Save activity") } },
        dismissButton = { TextButton(enabled = !busy, onClick = ::requestClose) { Text("Cancel") } })
    if (confirmDiscard) AlertDialog(onDismissRequest = { confirmDiscard = false }, title = { Text("Discard indoor draft?") },
        text = { Text("This machine activity has not been saved.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; onDismiss() }) { Text("Discard draft") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } })
}
