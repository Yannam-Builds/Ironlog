package com.ironlog.app.ui.screens.workout

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ironlog.app.domain.training.WarmupPreset
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.components.IronLogSwitch
import com.ironlog.app.ui.components.InlineDisclosure
import com.ironlog.app.ui.state.PendingWarmup
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.util.formatWeightFromKg

/** Presentation only: generation and session mutations remain with the exercise owner. */
@Composable
internal fun WarmupSection(
    stateKey: String,
    preset: WarmupPreset?,
    weightUnit: String,
    generatedWarmups: List<PendingWarmup>,
    pendingWarmups: List<PendingWarmup>,
    hasLoggedSets: Boolean,
    workingWeightKg: Double,
    errors: List<String> = emptyList(),
    onQueue: () -> Unit,
    onLog: (PendingWarmup) -> Unit,
    onSkip: (PendingWarmup) -> Unit,
    onDismiss: () -> Unit,
    initiallyEnabled: Boolean = true,
    loggedSetCount: Int = if (hasLoggedSets) 1 else 0,
) {
    val c = useTheme()
    var enabled by rememberSaveable(stateKey) { mutableStateOf(initiallyEnabled) }
    var expanded by rememberSaveable(stateKey) { mutableStateOf(false) }
    var confirmDismiss by rememberSaveable(stateKey) { mutableStateOf(false) }
    val pendingIdentity = pendingWarmups.map { it.id }
    LaunchedEffect(stateKey, pendingIdentity, hasLoggedSets, loggedSetCount) {
        if (pendingWarmups.isNotEmpty() || hasLoggedSets) expanded = false
    }
    val summary = when {
        pendingWarmups.isNotEmpty() -> "Warm-up · ${pendingWarmups.size} queued"
        !enabled -> "Warm-up off"
        generatedWarmups.isNotEmpty() -> "Warm-up · ${generatedWarmups.size} suggested sets"
        workingWeightKg <= 0 -> "Warm-up · enter working load"
        else -> "Warm-up · no lighter sets"
    }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().background(c.faint, RoundedCornerShape(12.dp))) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }) {
                    Text(summary, color = c.subtext, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null, tint = c.muted, modifier = Modifier.size(20.dp))
                }
                WarmupPresetControl(preset, weightUnit)
            }
            if (enabled && generatedWarmups.isNotEmpty()) {
                TextButton(enabled = preset != null, onClick = { onQueue(); expanded = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (pendingWarmups.isEmpty()) "Insert ${generatedWarmups.size} warm-up sets" else "Replace queue · ${generatedWarmups.size} sets")
                }
            } else if (!enabled) {
                TextButton(onClick = { enabled = true; expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Enable warm-ups") }
            }
        }
        // Preference/generation failures remain visible even when the section is off or collapsed.
        errors.filter { it.isNotBlank() }.distinct().forEach { Text(it, color = c.danger) }
        InlineDisclosure(expanded) {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Warm-up suggestions", color = c.subtext, modifier = Modifier.weight(1f))
                    IronLogSwitch(checked = enabled, onCheckedChange = { enabled = it }, modifier = Modifier.semantics { contentDescription = "Warm-up suggestions" })
                }
                if (enabled && generatedWarmups.isNotEmpty()) {
                    // A bounded scroll keeps long custom presets from taking over the exercise card.
                    Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                        generatedWarmups.forEach { target -> Text("${formatWeightFromKg(target.weightKg, weightUnit)} × ${target.reps}", color = c.subtext) }
                    }
                }
                if (enabled && generatedWarmups.isEmpty()) Text(
                    if (workingWeightKg <= 0) "Enter a working load to see warm-up sets rounded to your equipment."
                    else "No lighter warm-up sets are available for this load and equipment.", color = c.subtext)
                if (pendingWarmups.isNotEmpty()) TextButton(onClick = { confirmDismiss = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dismiss pending warm-ups") }
            }
        }
        // Queued work remains actionable regardless of the suggestions toggle.
        pendingWarmups.firstOrNull()?.let { next ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text("Next warm-up · ${formatWeightFromKg(next.weightKg, weightUnit)} × ${next.reps}", color = c.info)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onSkip(next) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Skip") }
                    Button(onClick = { onLog(next); expanded = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Log warm-up") }
                }
            }
        }
    }
    if (confirmDismiss) AlertDialog(onDismissRequest = { confirmDismiss = false }, containerColor = c.card,
        title = { Text("Dismiss pending warm-ups?") }, text = { Text("Logged sets stay saved.") },
        confirmButton = { TextButton(onClick = { confirmDismiss = false; onDismiss(); expanded = false }) { Text("Dismiss") } },
        dismissButton = { TextButton(onClick = { confirmDismiss = false }) { Text("Keep queue") } })
}
