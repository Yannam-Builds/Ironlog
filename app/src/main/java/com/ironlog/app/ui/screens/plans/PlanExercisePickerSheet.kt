package com.ironlog.app.ui.screens.plans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.data.model.LegacyExerciseShape
import com.ironlog.app.data.repository.ExerciseRepository
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.settings.CreateExerciseScreen
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import com.ironlog.app.util.buildFilterChipOptions
import com.ironlog.app.util.exerciseAliasMatchingQuery
import com.ironlog.app.util.getExerciseFilterSummary
import com.ironlog.app.util.matchesExerciseFilter
import com.ironlog.app.util.queryExerciseSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanExercisePickerSheet(
    dayName: String,
    exercises: List<LegacyExerciseShape>,
    exerciseRepo: ExerciseRepository,
    onRefreshCatalog: suspend () -> Unit,
    onAdd: suspend (LegacyExerciseShape) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = useTheme()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var muscle by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val muscles = remember(exercises) {
        buildFilterChipOptions(exercises, includeCategory = false, includeEquipment = false)
    }
    val pool = remember(exercises, muscle) {
        exercises.filter { muscle == null || matchesExerciseFilter(it, muscle) }
    }
    val results = remember(pool, query) { queryExerciseSearch(pool, query) }
    LaunchedEffect(Unit) {
        try {
            onRefreshCatalog()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Could not refresh the exercise library. Close and reopen to retry."
        } finally {
            busy = false
        }
    }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value -> !busy || value != SheetValue.Hidden },
    )
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = c.bg,
    ) {
        if (creating) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.9f)) {
                CreateExerciseScreen(
                    initialName = query.trim(),
                    repo = exerciseRepo,
                    onBack = { creating = false },
                    onSaved = {
                        // Refresh the catalog; creation alone never adds a plan row.
                        busy = true
                        scope.launch {
                            try {
                                onRefreshCatalog()
                                query = ""
                                muscle = null
                                error = null
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                error = "Exercise saved, but the library could not refresh. Reopen the picker to retry."
                            } finally {
                                busy = false
                                creating = false
                            }
                        }
                    },
                )
            }
        } else {
            Column(
                Modifier.fillMaxWidth().fillMaxHeight(0.85f).appPadding(horizontal = 16.dp),
                verticalArrangement = appSpacedBy(8.dp),
            ) {
                Text("Add exercise to $dayName", color = c.text, fontSize = IronLogType.section.fontSize.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    enabled = !busy,
                    label = { Text("Search exercises") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                LazyRow(horizontalArrangement = appSpacedBy(8.dp)) {
                    item {
                        FilterChip(selected = muscle == null, onClick = { muscle = null }, enabled = !busy, label = { Text("All") })
                    }
                    items(muscles, key = { it }) { item ->
                        FilterChip(selected = muscle == item, onClick = { muscle = if (muscle == item) null else item }, enabled = !busy, label = { Text(item) })
                    }
                }
                TextButton(onClick = { error = null; creating = true }, enabled = !busy) {
                    Text("Create custom exercise", color = c.text)
                }
                error?.let { Text(it, color = c.danger, modifier = Modifier.padding(vertical = 8.dp)) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (results.isEmpty()) item {
                        Text("No matching exercises", color = c.text, modifier = Modifier.appPadding(vertical = 8.dp))
                    }
                    items(results, key = { it.id }) { exercise ->
                        Column(
                            Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                if (!busy) {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        try {
                                            onAdd(exercise)
                                            onDismiss()
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            error = "Could not add the exercise. Please try again."
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            }.heightIn(min = 64.dp).appPadding(vertical = 12.dp),
                            verticalArrangement = appSpacedBy(4.dp),
                        ) {
                            Text(exercise.name, color = c.text, fontWeight = FontWeight.Medium)
                            exerciseAliasMatchingQuery(exercise, query)?.let { alias ->
                                Text("Also known as $alias", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                            }
                            Text(getExerciseFilterSummary(exercise), color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                        }
                        HorizontalDivider(color = c.cardBorder)
                    }
                }
            }
        }
    }
}
