package com.ironlog.app.ui.screens.stats

import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import com.ironlog.app.ui.theme.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.repository.HistoryRepository
import com.ironlog.app.ui.components.EmptyState
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.viewmodel.StatsViewModel
import com.ironlog.app.util.formatVolumeFromKg
import com.ironlog.app.ui.screens.workout.historySetSummary
import java.time.Instant
import com.ironlog.app.domain.gamification.parseHistoryInstant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import kotlin.math.max
import kotlin.math.min

private suspend fun dismissReminderAfterHistoryMutation(context: Context) {
    try {
        com.ironlog.app.services.WorkoutNotificationBridge
            .cancelReminderAfterDataMutation(context.applicationContext)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        // The history write is already authoritative. Do not report it as failed only
        // because Android could not immediately remove a now-stale reminder.
        Timber.w(error, "Could not dismiss stale reminder after history mutation")
    }
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(
    vm: StatsViewModel = viewModel(),
    onOpenProgressPhotos: () -> Unit = {},
    onGoHome: () -> Unit = {},
    onOpenCardioActivity: (String) -> Unit = {},
) {
    val c = useTheme()
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val historyRepository = remember { HistoryRepository() }
    val weightUnit = state.weightUnit
    val cardioHistory by com.ironlog.app.ui.screens.cardio.rememberCardioHistory()
    var activityFilter by remember { mutableStateOf(com.ironlog.app.domain.cardio.TrainingActivityFilter.ALL) }
    var editingLog by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.ironlog.app.ui.screens.history.HistoryEditSelectionSaver) { mutableStateOf<HistoryEntry?>(null) }
    var historicalDate by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var activeExerciseFilter by remember { mutableStateOf<String?>(null) }
    var showExerciseFilterSheet by remember { mutableStateOf(false) }
    // GAP-21: Bulk select/delete
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    val isSelectionMode = selectedIds.isNotEmpty()
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    // FIXED: 20 — confirmClearAll moved to SettingsScreen DATA & BACKUP section

    // Filter history by search query (matches workout name or any exercise name)
    val filteredHistory = remember(state.history, searchQuery, activeExerciseFilter) {
        var result = if (searchQuery.isBlank()) state.history
        else {
            val q = searchQuery.trim().lowercase()
            state.history.filter { entry ->
                entry.name.lowercase().contains(q) ||
                    entry.exercises.any { it.name.lowercase().contains(q) } ||
                    entry.date.substringBefore('T').contains(q)
            }
        }
        activeExerciseFilter?.let { filter ->
            result = result.filter { entry -> entry.exercises.any { it.name == filter } }
        }
        result
    }

    val allExerciseNames = remember(state.history) {
        state.history.flatMap { it.exercises.map { ex -> ex.name } }.distinct().sorted()
    }
    val timeline = remember(filteredHistory, cardioHistory.activities, searchQuery, activeExerciseFilter, activityFilter) {
        val cardio = if (activeExerciseFilter != null) emptyList() else cardioHistory.activities.filter {
            searchQuery.isBlank() || "${it.title} ${it.session.sport.displayName} ${it.session.startedAt?.timestampEpochMs?.let(java.time.Instant::ofEpochMilli)}".contains(searchQuery.trim(), true)
        }
        com.ironlog.app.domain.cardio.TrainingTimelinePolicy.activities(filteredHistory, cardio, activityFilter)
    }

    LazyColumn(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().padding(horizontal = 16.dp), verticalArrangement = com.ironlog.app.ui.theme.appCardSpacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 120.dp)) {
        item {
            Spacer(Modifier.height(appGapDp(16.dp)))
            Text(
                "Workout log",
                color = c.accent,
                fontSize = IronLogType.eyebrow.fontSize.sp,
                fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
                letterSpacing = IronLogType.eyebrow.letterSpacing.sp,
            )
            Text(
                "History",
                color = c.text,
                fontWeight = FontWeight(IronLogType.display.fontWeight),
                fontSize = IronLogType.title.fontSize.sp,
                lineHeight = IronLogType.title.lineHeight.sp,
            )
            Text(
                "${timeline.size} ${if (timeline.size == 1) "activity" else "activities"} in this view",
                color = c.muted,
                fontSize = IronLogType.body.fontSize.sp,
            )
            Spacer(Modifier.height(appGapDp(12.dp)))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.ironlog.app.domain.cardio.TrainingActivityFilter.entries.forEach { filter ->
                    com.ironlog.app.ui.components.IronLogFilterChip(selected = activityFilter == filter, onClick = { activityFilter = filter; selectedIds = emptySet() },
                        label = historyActivityFilterLabel(filter))
                }
            }
            cardioHistory.error?.let { Text(it, color = c.danger) }
            TextButton(onClick = { historicalDate = LocalDate.now().toString() }) {
                Text("Log past workout", color = c.accent)
            }
            // Search bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = appSpacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search workouts or exercises…", color = c.muted, fontSize = IronLogType.body.fontSize.sp) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear", tint = c.muted, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                IconButton(
                    onClick = { showExerciseFilterSheet = true },
                    modifier = Modifier
                        .size(48.dp)
                        .background(
                            if (activeExerciseFilter != null) c.accentSoft else c.surface,
                            androidx.compose.foundation.shape.RoundedCornerShape(IronLogRadius.md.dp)
                        )
                        .border(1.dp, if (activeExerciseFilter != null) c.accentBorder else c.cardBorder, androidx.compose.foundation.shape.RoundedCornerShape(IronLogRadius.md.dp)),
                ) {
                    Icon(
                        Icons.Outlined.FilterList,
                        contentDescription = "Filter by exercise",
                        tint = if (activeExerciseFilter != null) c.accent else c.muted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            // Active exercise filter chip
            activeExerciseFilter?.let { filter ->
                Spacer(Modifier.height(appGapDp(4.dp)))
                Row(
                    modifier = Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(IronLogRadius.full.dp))
                        .background(c.accentSoft)
                        .border(1.dp, c.accentBorder, androidx.compose.foundation.shape.RoundedCornerShape(IronLogRadius.full.dp))
                        .clickable { activeExerciseFilter = null }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = appSpacedBy(4.dp),
                ) {
                    Text(filter, color = c.accent, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Medium)
                    Icon(Icons.Outlined.Close, contentDescription = "Remove filter", tint = c.accent, modifier = Modifier.size(14.dp))
                }
            }
            Spacer(Modifier.height(appGapDp(8.dp)))
            // Progress Photos — styled card row
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(IronLogRadius.md.dp))
                    .background(c.card)
                    .clickable { onOpenProgressPhotos() }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(10.dp)) {
                    Icon(Icons.Outlined.CameraAlt, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Text("Progress photos", color = c.text, fontWeight = FontWeight(IronLogType.body.fontWeight), fontSize = IronLogType.body.fontSize.sp, letterSpacing = 0.8.sp)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = c.muted, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(appGapDp(4.dp)))
        }
        if (timeline.isEmpty()) {
            item {
                // CLAUDE-PHONE-003: distinguish a genuinely empty history from filters/search hiding entries.
                val copy = historyEmptyStateCopy(
                    hasAnyActivity = state.history.isNotEmpty() || cardioHistory.activities.isNotEmpty(),
                    searchQuery = searchQuery,
                    activityFilterLabel = activityFilter.takeIf { it != com.ironlog.app.domain.cardio.TrainingActivityFilter.ALL }
                        ?.let(::historyActivityFilterLabel),
                    exerciseFilter = activeExerciseFilter,
                )
                EmptyState(
                    icon = Icons.AutoMirrored.Outlined.Assignment,
                    headline = copy.headline,
                    body = copy.body,
                    ctaLabel = copy.ctaLabel,
                    onCta = if (copy.resetsFilters) { {
                        searchQuery = ""
                        activeExerciseFilter = null
                        activityFilter = com.ironlog.app.domain.cardio.TrainingActivityFilter.ALL
                    } } else onGoHome,
                )
            }
        }
        // FIXED: 18 — month-grouped sticky headers
        val grouped = timeline.groupBy { entry ->
            val instant = entry.occurredAt
            if (instant == Instant.EPOCH) "Unknown"
            else DateTimeFormatter.ofPattern("MMMM yyyy").withZone(ZoneId.systemDefault()).format(instant)
        }
        grouped.forEach { (monthLabel, unsortedEntries) ->
            val entries = unsortedEntries.sortedByDescending { it.occurredAt }
            stickyHeader(key = "header_$monthLabel") {
                Box(Modifier.fillMaxWidth().background(c.bg).appPadding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        monthLabel.uppercase(),
                        color = c.muted,
                        fontSize = IronLogType.eyebrow.fontSize.sp,
                        fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
                        letterSpacing = IronLogType.eyebrow.letterSpacing.sp,
                    )
                }
            }
            itemsIndexed(entries, key = { _, activity -> activity.key }) { index, activity ->
                if (activity is com.ironlog.app.domain.cardio.TrainingActivity.Cardio) {
                    com.ironlog.app.ui.screens.cardio.CardioHistoryCard(activity.activity, onOpenCardioActivity)
                } else {
                val h = (activity as com.ironlog.app.domain.cardio.TrainingActivity.Strength).workout
                val previousVolume = com.ironlog.app.ui.screens.history.previousComparableWorkout(h, state.history)?.volume
                val isSelected = h.id in selectedIds
                HistoryCard(
                    h = h,
                    weightUnit = weightUnit,
                    previousVolume = previousVolume,
                    isSelected = isSelected,
                    isSelectionMode = isSelectionMode,
                    onTap = {
                        if (isSelectionMode) {
                            selectedIds = if (isSelected) selectedIds - h.id else selectedIds + h.id
                        } else {
                            editingLog = h
                        }
                    },
                    onLongPress = {
                        selectedIds = selectedIds + h.id
                    },
                    onShare = if (isSelectionMode) null else { shareText ->
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share workout"))
                    },
                )
                }
            }
        }
        if (state.history.isNotEmpty()) {
            item { Spacer(Modifier.height(88.dp)) }
        }
    }

    // GAP-21: Floating bulk-delete bar
    if (isSelectionMode) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(c.danger)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { selectedIds = emptySet() }) {
                    Text("Cancel", color = c.textOnAccent, fontWeight = FontWeight.Bold, fontSize = IronLogType.body.fontSize.sp)
                }
                Text(
                    "${selectedIds.size} selected",
                    color = c.textOnAccent,
                    fontWeight = FontWeight.Bold,
                    fontSize = IronLogType.body.fontSize.sp,
                )
                TextButton(onClick = { showBulkDeleteConfirm = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(6.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = c.textOnAccent, modifier = Modifier.size(18.dp))
                        Text("DELETE (${selectedIds.size})", color = c.textOnAccent, fontWeight = FontWeight.Bold, fontSize = IronLogType.body.fontSize.sp)
                    }
                }
            }
        }
    }

    // GAP-21: Bulk-delete confirmation dialog
    if (showBulkDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            title = { Text("Delete ${selectedIds.size} workout${if (selectedIds.size == 1) "" else "s"}?", color = c.text) },
            text = { Text("This cannot be undone.", color = c.subtext) },
            confirmButton = {
                TextButton(onClick = {
                    val toDelete = selectedIds.toList()
                    showBulkDeleteConfirm = false
                    scope.launch {
                        try {
                            historyRepository.deleteWorkouts(toDelete)
                            dismissReminderAfterHistoryMutation(context)
                            vm.refresh()
                        } finally {
                            // Always clear selection — even if delete throws —
                            // so the selection mode is never permanently stuck.
                            selectedIds = emptySet()
                        }
                    }
                }) {
                    Text("Delete", color = c.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) {
                    Text("Cancel", color = c.muted)
                }
            },
            containerColor = c.card,
        )
    }

    historicalDate?.let { selectedDate ->
        com.ironlog.app.ui.screens.history.HistoricalWorkoutEntryHost(
            initialDate = selectedDate, weightUnit = weightUnit,
            onDismiss = { historicalDate = null },
        )
    }

    editingLog?.let { entry ->
        com.ironlog.app.ui.screens.history.HistoricalWorkoutEntryHost(
            initialDate = entry.date.take(10), weightUnit = weightUnit, editingEntry = entry,
            onDismiss = { editingLog = null; vm.refresh() },
        )
    }

    // FIXED: 20 — Clear All History AlertDialog moved to SettingsScreen

    if (showExerciseFilterSheet) {
        var filterQuery by remember { mutableStateOf("") }
        val visibleExerciseNames = remember(allExerciseNames, filterQuery) {
            allExerciseNames.filter { it.contains(filterQuery.trim(), ignoreCase = true) }
        }
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { showExerciseFilterSheet = false },
            containerColor = c.card,
            contentColor = c.text,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .appPadding(horizontal = 20.dp)
                    .appPadding(bottom = 32.dp),
                verticalArrangement = appSpacedBy(4.dp),
            ) {
                Text(
                    "Filter by exercise",
                    color = c.muted,
                    fontSize = IronLogType.eyebrow.fontSize.sp,
                    fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
                    letterSpacing = IronLogType.eyebrow.letterSpacing.sp,
                )
                Spacer(Modifier.height(appGapDp(8.dp)))
                OutlinedTextField(filterQuery, { filterQuery = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Search exercises") }, singleLine = true)
                if (allExerciseNames.isEmpty()) {
                    Text("No exercises in history yet.", color = c.muted, fontSize = IronLogType.body.fontSize.sp)
                } else {
                    if (visibleExerciseNames.isEmpty()) Text("No matching exercises.", color = c.muted)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                    items(visibleExerciseNames, key = { it }) { name ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    activeExerciseFilter = name
                                    showExerciseFilterSheet = false
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(name, color = c.text, fontSize = IronLogType.body.fontSize.sp)
                            if (activeExerciseFilter == name) {
                                Icon(Icons.Outlined.Close, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(
    h: HistoryEntry,
    weightUnit: String,
    previousVolume: Double? = null,
    isSelected: Boolean = false,
    isSelectionMode: Boolean = false,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    onShare: ((String) -> Unit)? = null,
) {
    val c = useTheme()
    val instant = parseHistoryInstant(h.date)
    val dateStr = instant?.let { DateTimeFormatter.ofPattern("dd MMM yy").withZone(ZoneId.systemDefault()).format(it) } ?: "Unknown date"
    val timeStr = instant?.let { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(it) } ?: "—"
    val volumeDelta = previousVolume?.let { h.volume - it }

    // FIXED: 16, 38 — Tonal background (no left bar per step 38 audit); IntrinsicSize.Min retained
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(IronLogRadius.lg.dp))
            .background(if (isSelected) c.accentSoft else c.card)
            .border(1.dp, if (isSelected) c.accent else c.cardBorder, RoundedCornerShape(IronLogRadius.lg.dp))
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress,
            ),
    ) {
        // Card body (no left bar — date shown top-right per step 38)
        Column(
            Modifier
                .weight(1f)
                .appPadding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = appSpacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    // Day name / workout name in accent
                    Text(
                        (h.name).uppercase(),
                        color = c.accent,
                        fontWeight = FontWeight(IronLogType.section.fontWeight),
                        fontSize = IronLogType.section.fontSize.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${h.sets} ${if (h.sets == 1) "set" else "sets"} · ${h.duration / 60} min",
                        color = c.muted,
                        fontSize = IronLogType.meta.fontSize.sp,
                    )
                    // Volume + delta
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = appSpacedBy(4.dp)) {
                        Text(
                            formatVolumeFromKg(h.volume, weightUnit),
                            color = c.subtext,
                            fontSize = IronLogType.meta.fontSize.sp,
                        )
                        if (volumeDelta != null) {
                            // FIXED: 21 — use theme tokens instead of raw Color
                            Text(
                                formatHistoryVolumeDelta(volumeDelta, weightUnit),
                                color = if (volumeDelta >= 0) c.success else c.danger,
                                fontSize = IronLogType.meta.fontSize.sp,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = appSpacedBy(4.dp)) {
                    if (isSelectionMode) {
                        Box(
                            Modifier
                                .size(22.dp)
                                .background(
                                    if (isSelected) c.accent else c.surface,
                                    CircleShape
                                )
                                .border(1.5.dp, if (isSelected) c.accent else c.cardBorder, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = c.textOnAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(dateStr, color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                            Text(timeStr, color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                        }
                    }
                    if (onShare != null) {
                        IconButton(
                            onClick = {
                                val exerciseLines = h.exercises.joinToString("\n") { ex ->
                                    val setsSummary = historySetSummary(ex, weightUnit)
                                    "  ${ex.name}: $setsSummary"
                                }
                                val shareText = buildString {
                                    append("🏋️ ${h.name} — $dateStr $timeStr\n")
                                    append("${h.sets} ${if (h.sets == 1) "set" else "sets"} · ${h.duration / 60} min · ${formatVolumeFromKg(h.volume, weightUnit)}\n")
                                    if (exerciseLines.isNotEmpty()) append("\n$exerciseLines\n")
                                    h.summaryText?.let { append("\n$it\n") }
                                    append("\nLogged with IronLog")
                                }
                                onShare(shareText)
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = "Share workout", tint = c.muted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            // Exercise breakdown: all exercises with set details
            if (h.exercises.isNotEmpty()) {
                Spacer(Modifier.height(appGapDp(4.dp)))
                h.exercises.forEach { ex ->
                    val setsSummary = historySetSummary(ex, weightUnit)
                    Text(
                        "${ex.name}: $setsSummary",
                        color = c.muted,
                        fontSize = IronLogType.meta.fontSize.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            h.summaryText?.let {
                Text(it, color = c.muted, fontSize = IronLogType.meta.fontSize.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            // FIXED: 19 — removed "Tap to edit" hint; card is tappable by its visible treatment
        }
    }
}

internal data class HistoryEditLocalFields(val date: String, val time: String)

internal fun historyEditLocalFields(
    timestamp: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): HistoryEditLocalFields {
    parseHistoryInstant(timestamp, zoneId)?.atZone(zoneId)?.let { local ->
        return HistoryEditLocalFields(local.toLocalDate().toString(), local.toLocalTime().withSecond(0).withNano(0).toString())
    }
    val local = runCatching { LocalDateTime.parse(timestamp.replace(" ", "T")) }.getOrNull()
    return HistoryEditLocalFields(
        date = local?.toLocalDate()?.toString() ?: LocalDate.now(zoneId).toString(),
        time = local?.toLocalTime()?.withSecond(0)?.withNano(0)?.toString() ?: "00:00",
    )
}

internal fun parseHistoryEditTimestampOrNull(
    date: String,
    time: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String? =
    runCatching {
        val parsedDate = LocalDate.parse(date.trim())
        val parsedTime = LocalTime.parse(time.trim())
        LocalDateTime.of(parsedDate, parsedTime)
            .atZone(zoneId)
            .toInstant()
            .toString()
    }.getOrNull()

private fun parseHistoryDateTimeMillis(iso: String): Long {
    val existing = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
    if (existing != null) return existing
    return runCatching {
        val local = LocalDateTime.parse(iso.replace(" ", "T"))
        local.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrElse { System.currentTimeMillis() }
}



internal fun historyActivityFilterLabel(filter: com.ironlog.app.domain.cardio.TrainingActivityFilter): String = when (filter) {
    com.ironlog.app.domain.cardio.TrainingActivityFilter.ALL -> "All"
    com.ironlog.app.domain.cardio.TrainingActivityFilter.STRENGTH -> "Strength"
    else -> com.ironlog.app.domain.cardio.CardioSport.valueOf(filter.name).displayName
}

internal data class HistoryEmptyCopy(val headline: String, val body: String, val ctaLabel: String, val resetsFilters: Boolean)

/**
 * Empty-history copy (CLAUDE-PHONE-003). Only an athlete with no activity at all sees the first-session prompt;
 * any sport filter, exercise filter or search that hides existing entries offers a reset instead.
 */
internal fun historyEmptyStateCopy(
    hasAnyActivity: Boolean,
    searchQuery: String,
    activityFilterLabel: String?,
    exerciseFilter: String?,
): HistoryEmptyCopy {
    val query = searchQuery.trim()
    val narrowed = query.isNotEmpty() || activityFilterLabel != null || exerciseFilter != null
    if (!narrowed) {
        return if (hasAnyActivity) HistoryEmptyCopy("Nothing to show", "Your activities could not be listed in this view.", "GO TO TODAY", false)
        else HistoryEmptyCopy("No workouts yet", "Start your first session to see your history here.", "GO TO TODAY", false)
    }
    val parts = listOfNotNull(
        activityFilterLabel?.let { "$it activities" },
        exerciseFilter?.let { "with $it" },
        query.takeIf { it.isNotEmpty() }?.let { "matching \"$it\"" },
    )
    val headline = when {
        activityFilterLabel != null && exerciseFilter == null && query.isEmpty() -> "No $activityFilterLabel activities in this view"
        query.isNotEmpty() && activityFilterLabel == null && exerciseFilter == null -> "No results for \"$query\""
        else -> "No matching activities"
    }
    val body = if (hasAnyActivity) "No ${parts.joinToString(" ")} yet. Your other activities are still saved."
        else "Nothing logged yet. Start your first session to see your history here."
    return HistoryEmptyCopy(headline, body, if (query.isNotEmpty() && activityFilterLabel == null && exerciseFilter == null) "CLEAR SEARCH" else "SHOW ALL", true)
}
