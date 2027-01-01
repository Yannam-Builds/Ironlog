package com.ironlog.app.ui.screens.workout

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.*
import com.ironlog.app.domain.training.*
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.util.convertKgToUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class WarmupPreferenceState(val preset: WarmupPreset? = null, val error: String? = null)

@Composable
internal fun rememberWarmupPreferences(): State<WarmupPreferenceState> = produceState(WarmupPreferenceState()) {
    try {
        observeEntityChanges({ ObjectBox.store }, AppSettingEntity::class.java).collect {
            value = try { WarmupPreferenceState(WarmupPreferencesRepository().read()) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { WarmupPreferenceState(error = failure.message ?: "Warm-up preferences could not load") }
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (failure: Exception) { value = WarmupPreferenceState(error = failure.message ?: "Warm-up preferences could not load") }
}

@Composable
internal fun WarmupPresetControl(preset: WarmupPreset?, weightUnit: String) {
    val c = useTheme()
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var steps by remember { mutableStateOf(preset?.steps.orEmpty()) }
    var increment by remember { mutableStateOf("") }
    var rounding by remember { mutableStateOf(WarmupRounding.DOWN) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Drafts reset on opening, not on preference emissions while the user edits.
    IconButton(enabled = preset != null, onClick = {
        preset?.let {
            steps = it.steps.toList()
            increment = convertKgToUnit(it.incrementKg, weightUnit, 6).toString().removeSuffix(".0")
            rounding = it.rounding
            error = null
            open = true
        }
    }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Settings, contentDescription = "Edit warm-up preset", tint = c.muted) }
    if (open) {
        val validation = runCatching { warmupPresetFromDraft(steps, rounding, increment, weightUnit) }
        AlertDialog(onDismissRequest = { if (!busy) open = false }, containerColor = c.card,
            title = { Text("Warm-up steps") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Percent of working weight × reps", color = c.subtext)
                    steps.forEachIndexed { index, step ->
                        Column(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Step ${index + 1}", modifier = Modifier.weight(1f), color = c.subtext)
                                IconButton(enabled = !busy && steps.size > 1, onClick = { steps = steps.filterIndexed { i, _ -> i != index }; error = null }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Remove warm-up step ${index + 1}", tint = c.muted)
                                }
                            }
                            // Separate rows fit narrow dialogs and large text without shrinking tap targets.
                            WarmupStepper("Percent, step ${index + 1}", "${step.percent.toString().removeSuffix(".0")}%",
                                enabledDecrease = !busy && adjustWarmupStep(steps, index, percentDelta = -5.0) != null,
                                enabledIncrease = !busy && adjustWarmupStep(steps, index, percentDelta = 5.0) != null,
                                onDecrease = { adjustWarmupStep(steps, index, percentDelta = -5.0)?.let { steps = it }; error = null },
                                onIncrease = { adjustWarmupStep(steps, index, percentDelta = 5.0)?.let { steps = it }; error = null })
                            WarmupStepper("Reps, step ${index + 1}", "${step.reps} reps",
                                enabledDecrease = !busy && adjustWarmupStep(steps, index, repsDelta = -1) != null,
                                enabledIncrease = !busy && adjustWarmupStep(steps, index, repsDelta = 1) != null,
                                onDecrease = { adjustWarmupStep(steps, index, repsDelta = -1)?.let { steps = it }; error = null },
                                onIncrease = { adjustWarmupStep(steps, index, repsDelta = 1)?.let { steps = it }; error = null })
                        }
                    }
                    TextButton(enabled = !busy && appendWarmupStep(steps) != null, onClick = { appendWarmupStep(steps)?.let { steps = it }; error = null }) { Text("Add step (${steps.size}/12)") }
                    OutlinedTextField(increment, { increment = it; error = null }, enabled = !busy, singleLine = true,
                        label = { Text("Load increment ($weightUnit)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    Column {
                        FilterChip(rounding == WarmupRounding.DOWN, { rounding = WarmupRounding.DOWN }, enabled = !busy, label = { Text("Round down") })
                        FilterChip(rounding == WarmupRounding.NEAREST, { rounding = WarmupRounding.NEAREST }, enabled = !busy, label = { Text("Nearest load") })
                    }
                    Text("Uses your gym’s bar and plates. Requeue to update pending warm-ups; logged sets stay saved.", color = c.subtext)
                    (error ?: validation.exceptionOrNull()?.message)?.let { Text(it, color = c.danger) }
                }
            },
            confirmButton = { TextButton(enabled = !busy && validation.isSuccess, onClick = {
                val configured = validation.getOrNull() ?: return@TextButton
                busy = true
                scope.launch {
                    try { WarmupPreferencesRepository().save(configured); open = false }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: "Preset could not save" }
                    finally { busy = false }
                }
            }) { Text(if (busy) "Saving…" else "Save preset") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text("Cancel") } })
    }
}

@Composable
private fun WarmupStepper(label: String, value: String, enabledDecrease: Boolean, enabledIncrease: Boolean, onDecrease: () -> Unit, onIncrease: () -> Unit) {
    val c = useTheme()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = onDecrease, enabled = enabledDecrease, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Remove, contentDescription = "Decrease $label", tint = c.muted)
        }
        Text(value, color = c.text, modifier = Modifier.weight(1f).semantics { contentDescription = "$label: $value" })
        IconButton(onClick = onIncrease, enabled = enabledIncrease, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Add, contentDescription = "Increase $label", tint = c.muted)
        }
    }
}
