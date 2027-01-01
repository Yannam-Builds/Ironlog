package com.ironlog.app.ui.screens.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.model.HistoryExercise
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appSpacedBy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun RecentPerformanceControl(history: List<HistoryEntry>, exercise: HistoryExercise, dayUid: String?, unit: String,
    initialScope: com.ironlog.app.domain.training.PreviousPerformanceScope = com.ironlog.app.domain.training.PreviousPerformanceScope.ANY_WORKOUT,
    sourceWorkoutId: String? = null, sourceExerciseRowId: String? = null) {
    var open by remember(exercise.exerciseId) { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Recent performance") }
    if (open) RecentPerformanceSheet(history, exercise, dayUid, unit, onDismiss = { open = false },
        initialScope = initialScope, sourceWorkoutId = sourceWorkoutId, sourceExerciseRowId = sourceExerciseRowId)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun RecentPerformanceSheet(
    history: List<HistoryEntry>, exercise: HistoryExercise, dayUid: String?, unit: String,
    now: Instant = Instant.now(), onDismiss: () -> Unit,
    initialScope: com.ironlog.app.domain.training.PreviousPerformanceScope = com.ironlog.app.domain.training.PreviousPerformanceScope.ANY_WORKOUT,
    sourceWorkoutId: String? = null, sourceExerciseRowId: String? = null,
) {
    val c = useTheme()
    var sameDay by remember(exercise.exerciseId, dayUid, initialScope) {
        mutableStateOf(initialScope == com.ironlog.app.domain.training.PreviousPerformanceScope.SAME_PLAN_DAY)
    }
    val zone = ZoneId.systemDefault()
    // Derive only while open. Existing shared history already owns database observation.
    val evidence by produceState<Pair<List<RecentPerformance>, Boolean>?>(null, history, exercise, sameDay, dayUid, now, zone) {
        value = null
        value = withContext(Dispatchers.Default) {
            if (sameDay && dayUid.isNullOrBlank()) emptyList<RecentPerformance>() to false
            else {
                val scopeDay = dayUid.takeIf { sameDay }
                recentPerformances(history, exercise, scopeDay, now, zone) to
                    hasCompatiblePreviousSource(history, exercise, scopeDay, now, zone)
            }
        }
    }
    val rows = evidence?.first
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card, contentColor = c.text,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = appSpacedBy(12.dp)) {
            item {
                Column(verticalArrangement = appSpacedBy(6.dp)) {
                    Text("Recent performance", color = c.accent, fontSize = 12.sp, modifier = Modifier.semantics { heading() })
                    Text(exercise.name, color = c.text, fontSize = 22.sp)
                    Text("Retained working sets from completed workouts. A different setup is context, not a like-for-like target.", color = c.subtext, fontSize = 14.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !sameDay, onClick = { sameDay = false }, label = { Text("All workouts") }, modifier = Modifier.heightIn(min = 48.dp))
                        FilterChip(selected = sameDay, enabled = !dayUid.isNullOrBlank(), onClick = { sameDay = true }, label = { Text("This plan day") }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                    if (dayUid.isNullOrBlank()) Text("This plan day requires a planned workout.", color = c.subtext, fontSize = 12.sp)
                }
            }
            if (rows == null) item { Text("Loading recent sets…", color = c.subtext) }
            else if (sameDay && evidence?.second == false) item {
                Text("No compatible previous working sets for this plan day. Different setups below are context only.", color = c.subtext)
                TextButton(onClick = { sameDay = false }) { Text("View all workouts") }
            }
            else if (rows.isEmpty()) item {
                Text("No previous working sets in this view. Your current workout will appear after it is completed.", color = c.subtext)
            }
            itemsIndexed(rows.orEmpty(), key = { index, row -> "${row.workoutId}:${row.exercise.id}:$index" }) { _, row ->
                Surface(color = c.surface, contentColor = c.text, shape = MaterialTheme.shapes.medium, border = BorderStroke(1.dp, c.cardBorder)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = appSpacedBy(6.dp)) {
                        if (row.workoutId == sourceWorkoutId && row.exercise.id == sourceExerciseRowId)
                            Text("Current previous-set source", color = c.accent, fontSize = 12.sp)
                        Text(row.occurredAt.atZone(zone).format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm")), color = c.accent, fontSize = 12.sp)
                        Text(row.workoutName, color = c.text, fontSize = 16.sp)
                        Text(if (row.comparable) "Same tracking and equipment" else "Different or unrecorded setup", color = c.subtext, fontSize = 12.sp)
                        Text(listOfNotNull(row.exercise.name, row.exercise.equipment, row.exercise.trackingType).joinToString(" · "), color = c.muted, fontSize = 12.sp)
                        row.exercise.sets.take(12).forEachIndexed { index, set ->
                            Text("${index + 1}   ${recentSetLabel(row.exercise, set, unit)}", color = c.text, fontSize = 14.sp)
                        }
                        if (row.exercise.sets.size > 12) Text("${row.exercise.sets.size - 12} more sets in History", color = c.muted, fontSize = 12.sp)
                        row.exercise.note?.takeIf(String::isNotBlank)?.let { Text(it, color = c.subtext, fontSize = 14.sp) }
                    }
                }
            }
            item { TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back to workout") } }
        }
    }
}
