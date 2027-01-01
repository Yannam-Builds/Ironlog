package com.ironlog.app.ui.components

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.state.LoggedSet
import com.ironlog.app.ui.state.WorkoutAction
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appSpacedBy
import com.ironlog.app.util.convertKgToUnit
import com.ironlog.app.util.formatDurationShort
import com.ironlog.app.util.formatWeightFromKg

private val SetTypes = listOf("normal", "warmup", "drop", "failure", "amrap")
private val TypeLabel = mapOf("normal" to "W", "warmup" to "WU", "drop" to "DS", "failure" to "F", "amrap" to "AMRAP")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetRow(
    set: LoggedSet,
    setIndex: Int,
    exIndex: Int,
    dispatch: (WorkoutAction) -> Unit,
    effortTracking: String,
    hapticFeedback: Boolean,
    weightUnit: String = "kg",
    trackingType: String = "weight_reps",
) {
    val c = useTheme()
    var noteOpen by rememberSaveable(set.id) { mutableStateOf(false) }
    var editOpen by rememberSaveable(set.id) { mutableStateOf(false) }
    var menuOpen by remember(set.id) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(set.id) { mutableStateOf(false) }
    var effortOpen by rememberSaveable(set.id) { mutableStateOf<String?>(null) }
    val editLoad = if (trackingType == "duration_distance") set.weight else convertKgToUnit(set.weight, weightUnit, 3)
    var editWeight by rememberSaveable(set.id, editLoad) { mutableStateOf(editLoad.toCleanString()) }
    var editReps by rememberSaveable(set.id, set.reps) { mutableStateOf(set.reps.toCleanString()) }
    val parsedEdit = parseSetEditValues(editWeight, editReps)
    val typeKey = set.type.lowercase().ifBlank { "normal" }
    val typeColor = when (typeKey) {
        "warmup" -> c.info
        "drop" -> c.accent
        "failure" -> c.danger
        "amrap" -> c.gold
        else -> c.muted
    }
    val isTimeBased = trackingType.startsWith("duration")
    val isBodyweight = trackingType.contains("bodyweight")
    val isAssisted = trackingType == "assisted_bodyweight"
    val wrapEffort = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } < 360.dp || LocalDensity.current.fontScale > 1.3f
    val displayValue = when {
        isTimeBased -> "${formatDurationShort(set.durationSec ?: set.reps)}${if (trackingType == "duration_distance" && set.weight > 0) " · ${set.weight.toCleanString()} km" else ""}"
        isBodyweight -> "BW${if (set.weight > 0) " ${if (isAssisted) "−" else "+"} ${formatWeightFromKg(set.weight, weightUnit)}" else ""} × ${set.reps.toCleanString()}"
        else -> "${if (set.weight > 0) formatWeightFromKg(set.weight, weightUnit) else "BW"} × ${set.reps.toCleanString()}"
    }

    val effortBadges: @Composable () -> Unit = {
        FlowRow(horizontalArrangement = appSpacedBy(2.dp), maxItemsInEachRow = 2) {
            if (effortTracking == "rpe" || effortTracking == "both") EffortBadge("RPE", set.rpe?.toCleanString().orEmpty(), setIndex + 1, effortOpen == "RPE") {
                editOpen = false; noteOpen = false; effortOpen = if (effortOpen == "RPE") null else "RPE"
            }
            if (effortTracking == "rir" || effortTracking == "both") EffortBadge("RIR", set.rir?.toString().orEmpty(), setIndex + 1, effortOpen == "RIR") {
                editOpen = false; noteOpen = false; effortOpen = if (effortOpen == "RIR") null else "RIR"
            }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        // One resting row; controls may wrap at large font scales instead of clipping.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = appSpacedBy(4.dp)) {
            Column(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .semantics {
                    contentDescription = "Set ${setIndex + 1} type"
                    stateDescription = if (typeKey == "normal") "Working set" else typeKey
                }.clickable(role = Role.Button) {
                    val next = SetTypes[(SetTypes.indexOf(typeKey).coerceAtLeast(0) + 1) % SetTypes.size]
                    dispatch(WorkoutAction.SetType(exIndex, setIndex, next))
                }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text("${setIndex + 1}", color = c.muted, fontSize = 11.sp)
                Text(TypeLabel[typeKey] ?: typeKey.uppercase(), color = typeColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Column(Modifier.weight(1f)) {
                Text(displayValue, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.body.fontSize.sp)
                if (set.orm > 0 && !isTimeBased) Text("~${formatWeightFromKg(set.orm, weightUnit)} 1RM", color = c.muted, fontSize = IronLogType.micro.fontSize.sp)
            }
            if (!wrapEffort) effortBadges()
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Actions for set ${setIndex + 1}", tint = if (editOpen || noteOpen || !set.note.isNullOrBlank()) c.accent else c.muted)
                }
                IronLogDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Edit set") }, onClick = {
                        menuOpen = false; effortOpen = null; noteOpen = false
                        editWeight = editLoad.toCleanString(); editReps = set.reps.toCleanString(); editOpen = !editOpen
                    })
                    DropdownMenuItem(text = { Text(if (set.note.isNullOrBlank()) "Add note" else "Edit note") }, onClick = {
                        menuOpen = false; effortOpen = null; editOpen = false; noteOpen = !noteOpen
                    })
                    DropdownMenuItem(text = { Text("Delete set", color = c.danger) }, onClick = { menuOpen = false; confirmDelete = true })
                }
            }
        }
        if (wrapEffort) effortBadges()
        effortOpen?.let { label ->
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = appSpacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val selected = if (label == "RIR") set.rir?.toDouble() else set.rpe
                fun select(value: Double?) {
                    if (label == "RIR") dispatch(WorkoutAction.SetRir(exIndex, setIndex, value?.toInt()))
                    else dispatch(WorkoutAction.SetRpe(exIndex, setIndex, value))
                    effortOpen = null
                }
                TextButton(onClick = { select(null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Clear $label") }
                effortChipValues(label).forEach { value ->
                    FilterChip(selected = selected == value, onClick = { select(value) },
                        label = { Text(value.toCleanString()) },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$label ${value.toCleanString()} for set ${setIndex + 1}" })
                }
            }
        }
        AnimatedVisibility(editOpen) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(horizontalArrangement = appSpacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(editWeight, { editWeight = it }, label = { Text(when {
                        trackingType == "duration_distance" -> "DISTANCE (km)"
                        isAssisted -> "ASSISTANCE ($weightUnit)"
                        else -> weightUnit.uppercase()
                    }) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(editReps, { editReps = it }, label = { Text(if (isTimeBased) "SECONDS" else "REPS") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                if (parsedEdit == null) Text("Enter a valid load and positive ${if (isTimeBased) "seconds" else "reps"}.", color = c.danger)
                Row(horizontalArrangement = appSpacedBy(8.dp)) {
                    TextButton(onClick = { editOpen = false }) { Text("Cancel") }
                    Button(enabled = parsedEdit != null, onClick = {
                        parsedEdit?.let { (load, reps) -> dispatch(WorkoutAction.UpdateSet(exIndex, setIndex, load, reps)); editOpen = false }
                    }, colors = ButtonDefaults.buttonColors(containerColor = c.accent)) { Text("Save", color = c.textOnAccent) }
                }
            }
        }
        AnimatedVisibility(noteOpen) {
            OutlinedTextField(value = set.note.orEmpty(), onValueChange = { dispatch(WorkoutAction.SetNote(exIndex, setIndex, it)) },
                label = { Text("Note for set ${setIndex + 1}") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), minLines = 2)
        }
        if (!noteOpen && !set.note.isNullOrBlank()) Text(set.note.orEmpty(), color = c.muted, fontSize = IronLogType.meta.fontSize.sp,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { noteOpen = true }.padding(vertical = 8.dp))
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, containerColor = c.card,
        title = { Text("Delete set ${setIndex + 1}?") }, text = { Text(displayValue) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; dispatch(WorkoutAction.DeleteSet(exIndex, setIndex)) }) { Text("Delete set", color = c.danger) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep set") } })
}

@Composable
private fun EffortBadge(label: String, value: String, setNumber: Int, expanded: Boolean, onClick: () -> Unit) {
    val c = useTheme()
    Column(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .semantics { contentDescription = "$label for set $setNumber"; stateDescription = "${value.ifBlank { "Not recorded" }}, ${if (expanded) "expanded" else "collapsed"}" }
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp)
        .background(if (expanded) c.faint else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(8.dp)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(label, color = c.muted, fontSize = 10.sp)
        Text(value.ifBlank { "—" }, color = c.subtext, fontSize = 12.sp)
    }
}

internal fun isValidEffortInput(label: String, raw: String): Boolean {
    val value = raw.trim().replace(',', '.')
    if (value.isBlank()) return true
    return if (label == "RIR") value.toIntOrNull()?.let { it in 0..10 } == true
    else value.toDoubleOrNull()?.let { it.isFinite() && it in 1.0..10.0 } == true
}

private fun Double.toCleanString(): String = if (this % 1.0 == 0.0) this.toInt().toString() else this.toString()
