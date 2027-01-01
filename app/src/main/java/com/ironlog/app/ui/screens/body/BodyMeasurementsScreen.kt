package com.ironlog.app.ui.screens.body

import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.typographyTextStyle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ironlog.app.data.repository.BodyMeasurementInput
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.viewmodel.BodyMeasurementUiRow
import com.ironlog.app.ui.viewmodel.BodyWeightUiRow
import com.ironlog.app.util.convertUnitToKg
import com.ironlog.app.util.formatWeightFromKg
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private data class MeasurementField(val key: String, val label: String, val unit: String)
private val MEASUREMENT_FIELDS = listOf(
    MeasurementField("chest", "Chest", "cm"),
    MeasurementField("waist", "Waist", "cm"),
    MeasurementField("hips", "Hips", "cm"),
    MeasurementField("shoulders", "Shoulders", "cm"),
    MeasurementField("neck", "Neck", "cm"),
    MeasurementField("arms", "Arms", "cm"),
    MeasurementField("thighs", "Thighs", "cm"),
    MeasurementField("calves", "Calves", "cm"),
    MeasurementField("bodyFat", "Body Fat", "%"),
)

private val INCREASE_GOOD = setOf("chest", "shoulders", "arms", "thighs", "calves")

data class MeasurementDisplayRow(
    val id: String,
    val date: String,
    val values: Map<String, Double?>,
)

fun parseMeasurementExtras(notes: String?): Map<String, Double> {
    if (notes.isNullOrBlank() || !notes.startsWith("{")) return emptyMap()
    return runCatching {
        Json.parseToJsonElement(notes).jsonObject.mapNotNull { (k, v) ->
            v.jsonPrimitive.doubleOrNull?.let { k to it }
        }.toMap()
    }.getOrDefault(emptyMap())
}

fun mapMeasurementRow(row: BodyMeasurementUiRow): MeasurementDisplayRow {
    val extras = parseMeasurementExtras(row.notes)
    return MeasurementDisplayRow(
        id = row.id,
        date = row.date,
        values = mapOf(
            "chest" to row.chest,
            "waist" to row.waist,
            "arms" to row.arm,
            "thighs" to row.thigh,
            "hips" to extras["hips"],
            "shoulders" to extras["shoulders"],
            "neck" to extras["neck"],
            "calves" to extras["calves"],
            "bodyFat" to extras["bodyFat"],
        ).mapValues { (key, value) -> value?.takeIf { validMeasurementValue(it, key == "bodyFat") } },
    )
}

private fun getCurrentAndDelta(fieldKey: String, rows: List<MeasurementDisplayRow>): Pair<Double?, Double?> {
    val entries = rows.filter { it.values[fieldKey] != null }
    val current = entries.firstOrNull()?.values?.get(fieldKey)
    val prev = if (entries.size >= 2) entries[1].values[fieldKey] else null
    val delta = if (current != null && prev != null) current - prev else null
    return Pair(current, delta)
}

private fun getMiniChartData(fieldKey: String, rows: List<MeasurementDisplayRow>): List<Double> =
    rows.filter { it.values[fieldKey] != null }.take(20).reversed().mapNotNull { it.values[fieldKey] }

private fun formatBWHistoryDate(dateStr: String): String = runCatching {
    DateTimeFormatter.ofPattern("dd MMM", Locale.UK)
        .format(Instant.parse(dateStr).atZone(ZoneId.systemDefault()))
}.getOrElse { dateStr.substringBefore('T') }

@Composable
fun BodyMeasurementsScreen(
    measurements: List<BodyMeasurementUiRow>,
    bodyWeight: List<BodyWeightUiRow>,
    weightUnit: String = "kg",
    hapticFeedback: Boolean = true,
    onBack: () -> Unit = {},
    onLogBodyWeight: suspend (BodyMeasurementInput) -> Unit,
    onAddMeasurement: suspend (BodyMeasurementInput) -> Unit,
    onDeleteMeasurement: suspend (String) -> Unit = { com.ironlog.app.data.repository.BodyMeasurementRepository().deleteBodyMeasurement(it) },
) {
    val colors = useTheme()
    var activeTab by remember { mutableIntStateOf(0) }
    var showAddMeasurements by remember { mutableStateOf(false) }
    var savingMeasurement by remember { mutableStateOf(false) }
    var alert by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val measurementRows = remember(measurements, weightUnit) {
        measurements.map { mapMeasurementRow(it) }.filter { row -> row.values.values.any { it != null } }.map { row ->
            row.copy(values = row.values.mapValues { (key, value) -> value?.let { measurementDisplayValue(it, weightUnit, key == "bodyFat") } })
        }
    }
    val displayFields = remember(weightUnit) { MEASUREMENT_FIELDS.map { it.copy(unit = if (it.key == "bodyFat") "%" else if (weightUnit == "lbs") "in" else "cm") } }
    val settingsRepo = remember { SettingsRepository() }
    var weightGoal by remember { mutableStateOf<Double?>(null) }
    var pendingDeleteMeasurement by remember { mutableStateOf<String?>(null) }
    var deletingMeasurement by remember { mutableStateOf(false) }
    // GAP-28: expanded measurement full chart
    var expandedMeasurement by remember { mutableStateOf<String?>(null) }
    var expandedRange by remember { mutableStateOf("All") }

    // Goal state for measurement fields
    var measurementGoals by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    LaunchedEffect(Unit) {
        weightGoal = settingsRepo.getString("bodyweight_goal")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
        val goals = mutableMapOf<String, Double>()
        MEASUREMENT_FIELDS.forEach { field ->
            val g = settingsRepo.getString("measure_goal_${field.key}")?.toDoubleOrNull()
            if (g != null && validMeasurementValue(g, field.key == "bodyFat")) goals[field.key] = g
        }
        measurementGoals = goals
    }

    Column(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.accent)
            }
            Text(
                "Body tracking",
                color = colors.text,
                fontWeight = FontWeight.Bold,
                fontSize = IronLogType.section.fontSize.sp,
            )
        }
        // Tab bar
        TabRow(
            selectedTabIndex = activeTab,
            containerColor = colors.bg,
            contentColor = colors.accent,
        ) {
            listOf("WEIGHT", "MEASUREMENTS").forEachIndexed { idx, label ->
                Tab(
                    selected = activeTab == idx,
                    onClick = { activeTab = idx },
                    text = {
                        Text(
                            label,
                            fontSize = IronLogType.meta.fontSize.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.sp,
                            color = if (activeTab == idx) colors.accent else colors.muted,
                        )
                    },
                )
            }
        }

        if (activeTab == 0) {
            BodyWeightScreen(bodyWeight, weightUnit, weightGoal, hapticFeedback, onBack,
                onLogBodyWeight = onLogBodyWeight,
                onDeleteBodyWeightEntry = { com.ironlog.app.data.repository.BodyMeasurementRepository().deleteBodyWeightOnly(it) },
                onSetGoalWeight = { settingsRepo.setString("bodyweight_goal", it?.toString().orEmpty()); weightGoal = it }, embedded = true)
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding()) {

                Button(
                    onClick = { showAddMeasurements = true },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("+ ADD MEASUREMENT", fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                }
                Spacer(Modifier.height(appGapDp(20.dp)))

                // 2-column grid
                displayFields.chunked(2).forEach { row ->
                    Row(
                        horizontalArrangement = appSpacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth().appPadding(bottom = 12.dp),
                    ) {
                        row.forEach { field ->
                            MeasurementFieldCard(
                                field = field,
                                rows = measurementRows,
                                goal = measurementGoals[field.key]?.let { measurementDisplayValue(it, weightUnit, field.key == "bodyFat") },
                                onGoalSaved = { newGoal ->
                                    measurementGoals = measurementGoals.toMutableMap().also { map ->
                                        if (newGoal != null) map[field.key] = newGoal else map.remove(field.key)
                                    }
                                },
                                onExpandTap = {
                                    expandedRange = "All"
                                    expandedMeasurement = field.key
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }

                // Last logged
                if (measurementRows.isNotEmpty()) {
                    Text(
                        "Last logged: ${formatBWHistoryDate(measurementRows.first().date)}",
                        color = colors.muted,
                        fontSize = IronLogType.meta.fontSize.sp,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().appPadding(top = 8.dp),
                    )
                }
            }
        }
    }

    if (showAddMeasurements) {
        AddMeasurementBottomSheet(
            fields = displayFields, saving = savingMeasurement,
            onDismiss = { if (!savingMeasurement) showAddMeasurements = false },
            onSave = { values ->
                if (savingMeasurement) return@AddMeasurementBottomSheet
                val hasAny = MEASUREMENT_FIELDS.any { !values[it.key].isNullOrBlank() }
                if (!hasAny) {
                    alert = "Enter at least one measurement value."
                    return@AddMeasurementBottomSheet
                }
                val parsed = try { values.filterValues { it.isNotBlank() }.mapValues { (key, raw) ->
                    val number = requireNotNull(raw.trim().replace(',', '.').toDoubleOrNull()) { "Enter a valid number for $key." }
                    require(number.isFinite() && number > 0 && (key != "bodyFat" || number <= 100)) { "Review the value for $key." }
                    measurementCanonicalValue(number, weightUnit, key == "bodyFat").also { require(validMeasurementValue(it, key == "bodyFat")) { "Review the value for $key." } }
                } } catch (failure: IllegalArgumentException) { alert = failure.message; return@AddMeasurementBottomSheet }
                val extrasEntries = listOf("hips", "shoulders", "neck", "calves", "bodyFat")
                    .mapNotNull { key -> parsed[key]?.let { key to JsonPrimitive(it) } }
                    .toMap()
                val notes = if (extrasEntries.isNotEmpty()) JsonObject(extrasEntries).toString() else ""
                savingMeasurement = true
                scope.launch {
                    try {
                    onAddMeasurement(
                        BodyMeasurementInput(
                            measuredAt = System.currentTimeMillis(),
                            bodyweight = null,
                            chest = parsed["chest"],
                            waist = parsed["waist"],
                            arm = parsed["arms"],
                            thigh = parsed["thighs"],
                            notes = notes,
                        ),
                    )
                    showAddMeasurements = false
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { alert = "Could not save measurements. Your entries are retained." }
                    finally { savingMeasurement = false }
                }
            },
        )
    }

    alert?.let {
        AlertDialog(
            onDismissRequest = { alert = null },
            confirmButton = { TextButton({ alert = null }) { Text("OK") } },
            title = { Text(if (activeTab == 0) "Invalid weight" else "No data") },
            text = { Text(it) },
        )
    }

    // GAP-28: Full trend chart dialog for expanded measurement
    expandedMeasurement?.let { fieldKey ->
        val field = displayFields.find { it.key == fieldKey }
        if (field != null) {
            MeasurementTrendDialog(
                field = field,
                rows = measurementRows,
                selectedRange = expandedRange,
                onRangeChange = { expandedRange = it },
                onDismiss = { expandedMeasurement = null },
                onDelete = { pendingDeleteMeasurement = it },
            )
        }
    }
    pendingDeleteMeasurement?.let { id ->
        AlertDialog(onDismissRequest = { if (!deletingMeasurement) pendingDeleteMeasurement = null },
            title = { Text("Delete measurement entry?") },
            text = { Text("This removes every measurement saved in this entry, including body weight if recorded together. This cannot be undone.") },
            confirmButton = { TextButton(enabled = !deletingMeasurement, onClick = {
                deletingMeasurement = true
                scope.launch {
                    try { onDeleteMeasurement(id); pendingDeleteMeasurement = null }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { pendingDeleteMeasurement = null; alert = "Could not delete the entry. Try again." }
                    finally { deletingMeasurement = false }
                }
            }) { Text(if (deletingMeasurement) "Deleting…" else "Delete", color = colors.danger) } },
            dismissButton = { TextButton(enabled = !deletingMeasurement, onClick = { pendingDeleteMeasurement = null }) { Text("Cancel") } })
    }

}

@Composable
private fun MeasurementFieldCard(
    field: MeasurementField,
    rows: List<MeasurementDisplayRow>,
    goal: Double?,
    onGoalSaved: (Double?) -> Unit,
    modifier: Modifier = Modifier,
    onExpandTap: () -> Unit = {},
) {
    val colors = useTheme()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    // Hoist SettingsRepository so it is created once per card, not on every keypress / focus change.
    val settingsRepo = remember { SettingsRepository() }
    val (current, delta) = remember(field.key, rows) { getCurrentAndDelta(field.key, rows) }
    val chartData = remember(field.key, rows) { getMiniChartData(field.key, rows) }
    val deltaColor = when {
        delta == null || abs(delta) < 0.05 -> colors.subtext
        INCREASE_GOOD.contains(field.key) -> if (delta > 0) colors.success else colors.warning
        else -> if (delta < 0) colors.success else colors.warning
    }

    // Goal input state — pre-fill from the persisted goal
    var goalInput by remember(goal) { mutableStateOf(goal?.let { java.lang.String.format(Locale.US, "%.1f", it) } ?: "") }
    var hadFocus by remember { mutableStateOf(false) }
    var savingGoal by remember { mutableStateOf(false) }
    var goalError by remember { mutableStateOf<String?>(null) }

    fun persistGoal(input: String) {
        if (savingGoal || input == (goal?.let { java.lang.String.format(Locale.US, "%.1f", it) } ?: "")) return
        val parsed = input.trim().replace(',', '.').toDoubleOrNull()
        if (input.isNotBlank() && (parsed == null || !parsed.isFinite() || parsed <= 0 || field.key == "bodyFat" && parsed > 100)) {
            goalError = "Enter a positive ${field.unit} goal."; return
        }
        val canonical = parsed?.let { if (field.unit == "in") it * 2.54 else it }
        if (canonical != null && !validMeasurementValue(canonical, field.key == "bodyFat")) {
            goalError = "Enter a valid ${field.unit} goal."; return
        }
        savingGoal = true
        scope.launch {
            try {
                settingsRepo.setString("measure_goal_${field.key}", canonical?.toString().orEmpty())
                onGoalSaved(canonical); goalError = null
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { goalError = "Could not save goal. Try again." }
            finally { savingGoal = false }
        }
    }

    Column(
        modifier
            .background(colors.card, RoundedCornerShape(14.dp))
            .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
            .padding(12.dp)
            .defaultMinSize(minHeight = 90.dp),
    ) {
        Text(field.label.uppercase(), color = colors.muted, fontSize = IronLogType.micro.fontSize.sp, letterSpacing = 0.sp)
        Spacer(Modifier.height(appGapDp(6.dp)))
        if (current == null) {
            Text("—", color = colors.faint, fontSize = IronLogType.title.fontSize.sp, fontWeight = FontWeight.Light)
        } else {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = appSpacedBy(4.dp),
            ) {
                Text(
                    java.lang.String.format(Locale.US, "%.1f", current),
                    color = colors.text,
                    fontSize = IronLogType.title.fontSize.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(field.unit, color = colors.subtext, fontSize = IronLogType.meta.fontSize.sp)
                delta?.let {
                    val sign = if (it > 0) "+" else ""
                    Text(
                        "$sign${java.lang.String.format(Locale.US, "%.1f", it)}",
                        color = deltaColor,
                        fontSize = IronLogType.meta.fontSize.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (chartData.size >= 2) {
                Spacer(Modifier.height(appGapDp(6.dp)))
                Box(Modifier.fillMaxWidth().clickable { onExpandTap() }) {
                    MeasurementMiniChart(chartData, colors.accent)
                    // Subtle expand hint
                    Text(
                        "Tap to expand",
                        color = colors.muted.copy(alpha = 0.5f),
                            fontSize = IronLogType.micro.fontSize.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).appPadding(2.dp),
                    )
                }
            }
        }

        // ── Goal row ────────────────────────────────────────────────────────────
        Spacer(Modifier.height(appGapDp(8.dp)))
        OutlinedTextField(
            value = goalInput,
            onValueChange = { goalInput = it },
            singleLine = true,
            placeholder = { Text("Goal", fontSize = IronLogType.meta.fontSize.sp, color = colors.faint) },
            label = { Text("Goal (${field.unit})", fontSize = IronLogType.micro.fontSize.sp, color = colors.muted) },
                        textStyle = typographyTextStyle(TextStyle(fontSize = IronLogType.meta.fontSize.sp, color = colors.text)),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.clearFocus()
                    persistGoal(goalInput)
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focusState ->
                    if (focusState.isFocused) hadFocus = true
                    else if (hadFocus) { hadFocus = false; persistGoal(goalInput) }
                },
        )

        goalError?.let { Text(it, color = colors.danger) }
        TextButton(onClick = onExpandTap, modifier = Modifier.heightIn(min = 48.dp)) { Text("History & details") }
        // Delta-to-goal label
        if (current != null && goal != null) {
            val deltaToGoal = goal - current
            val withinFivePercent = goal != 0.0 && abs(deltaToGoal) / abs(goal) <= 0.05
            val goalLabelColor = if (withinFivePercent) colors.success else colors.muted
            val sign = if (deltaToGoal > 0) "+" else ""
            Spacer(Modifier.height(appGapDp(4.dp)))
            Text(
                "${sign}${deltaToGoal.roundToInt()} ${field.unit} to goal",
                color = goalLabelColor,
                fontSize = IronLogType.micro.fontSize.sp,
            )
        }
    }
}

@Composable
private fun MeasurementMiniChart(data: List<Double>, accentColor: Color) {
    // Need at least 2 points; a single point causes division-by-zero in the x-position formula.
    if (data.size < 2) return
    val minV = data.minOrNull() ?: 0.0
    val maxV = data.maxOrNull() ?: 1.0
    val range = (maxV - minV).takeIf { it != 0.0 } ?: 1.0
    Canvas(Modifier.fillMaxWidth().height(60.dp)) {
        val pad = 6f
        val pts = data.mapIndexed { i, v ->
            val x = pad + (i.toFloat() / (data.size - 1)) * (size.width - pad * 2)
            val y = size.height - pad - (((v - minV) / range).toFloat()) * (size.height - pad * 2)
            Offset(x, y)
        }
        val baselineY = size.height - pad
        // Gradient fill under the line
        val fillPath = Path().apply {
            moveTo(pts.first().x, baselineY)
            pts.forEach { lineTo(it.x, it.y) }
            lineTo(pts.last().x, baselineY)
            close()
        }
        drawPath(
            fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(accentColor.copy(alpha = 0.25f), Color.Transparent),
                startY = pad,
                endY = baselineY,
            ),
        )
        val path = Path().apply {
            moveTo(pts.first().x, pts.first().y)
            pts.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(path, accentColor, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
        drawCircle(accentColor, 3f, pts.last())
    }
}

/** GAP-28: Full-size trend chart dialog for a single measurement field with date-range filter. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeasurementTrendDialog(
    field: MeasurementField,
    rows: List<MeasurementDisplayRow>,
    selectedRange: String,
    onRangeChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (String) -> Unit,
) {
    val c = useTheme()
    val rangeOptions = listOf("30D", "90D", "1Y", "All")
    val cutoffMs = remember(selectedRange) {
        val now = System.currentTimeMillis()
        when (selectedRange) {
            "30D" -> now - 30L * 86_400_000L
            "90D" -> now - 90L * 86_400_000L
            "1Y"  -> now - 365L * 86_400_000L
            else  -> 0L
        }
    }
    val filteredData = remember(field.key, rows, cutoffMs) {
        rows.filter { row ->
            val rowMs = runCatching { java.time.Instant.parse(row.date).toEpochMilli() }.getOrDefault(0L)
            rowMs >= cutoffMs && row.values[field.key] != null
        }.reversed().mapNotNull { it.values[field.key] }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.96f)
                .clip(RoundedCornerShape(16.dp))
                .background(c.card)
                .heightIn(max = 700.dp).verticalScroll(rememberScrollState()).appPadding(20.dp),
            verticalArrangement = appSpacedBy(12.dp),
        ) {
            // Header
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(field.label.uppercase(), color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.eyebrow.fontSize.sp, letterSpacing = 0.sp)
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close", color = c.muted) }
            }

            // Range filter chips
            FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(4.dp)) {
                rangeOptions.forEach { opt ->
                    val selected = opt == selectedRange
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(IronLogRadius.full.dp))
                            .background(if (selected) c.accent else c.surface)
                            .border(1.dp, if (selected) c.accent else c.cardBorder, RoundedCornerShape(IronLogRadius.full.dp))
                            .clickable { onRangeChange(opt) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(opt, color = if (selected) c.textOnAccent else c.subtext, fontSize = IronLogType.meta.fontSize.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Text("Measurement history", color = c.text, fontWeight = FontWeight.Bold)
            val historyRows = rows.filter { row -> row.values[field.key] != null &&
                (com.ironlog.app.domain.gamification.parseHistoryInstant(row.date)?.toEpochMilli() ?: Long.MIN_VALUE) >= cutoffMs }
            if (historyRows.isEmpty()) Text("No entries in this range.", color = c.muted)
            else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
                items(historyRows, key = { it.id }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(formatBWHistoryDate(row.date), color = c.subtext)
                            Text(java.lang.String.format(Locale.US, "%.1f %s", row.values[field.key], field.unit), color = c.text)
                        }
                        TextButton(onClick = { onDelete(row.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Delete entry", color = c.danger) }
                    }
                }
            }
            // Full chart
            if (filteredData.size >= 2) {
                MeasurementMiniChart(filteredData, c.accent)
                Text("${filteredData.size} data points", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
            } else {
                Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                    Text("Not enough data for selected range", color = c.muted, fontSize = IronLogType.body.fontSize.sp)
                }
            }
        }
    }
}

@Composable
private fun AddMeasurementBottomSheet(
    fields: List<MeasurementField>,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (Map<String, String>) -> Unit,
) {
    val colors = useTheme()
    val values = remember { mutableStateMapOf<String, String>() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.9f)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(colors.card),
            ) {
                // Header
                Row(
                    Modifier.fillMaxWidth()
                        .border(width = 1.dp, color = colors.faint, shape = RoundedCornerShape(0.dp))
                        .appPadding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Add measurement",
                        color = colors.text,
                        fontSize = IronLogType.meta.fontSize.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp,
                    )
                    Text(
                        "✕",
                        color = colors.muted,
                        fontSize = IronLogType.section.fontSize.sp,
                        modifier = Modifier.clickable(onClick = onDismiss).padding(4.dp),
                    )
                }

                // Field rows
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .appPadding(horizontal = 20.dp),
                ) {
                    fields.forEach { f ->
                        Row(
                            Modifier.fillMaxWidth()
                                .appPadding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${f.label} (${f.unit})",
                                color = colors.subtext,
                                fontSize = IronLogType.body.fontSize.sp,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = values[f.key] ?: "", enabled = !saving,
                                onValueChange = { values[f.key] = it },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.width(100.dp),
                                singleLine = true,
                                placeholder = { Text("—", textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth()) },
                                textStyle = typographyTextStyle(TextStyle(
                                    fontSize = IronLogType.section.fontSize.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.End,
                                )),
                            )
                        }
                        HorizontalDivider(color = colors.faint)
                    }
                    Spacer(Modifier.height(appGapDp(28.dp)))
                    Button(
                        onClick = { onSave(values) }, enabled = !saving,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(if (saving) "SAVING…" else "SAVE", fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                    }
                    Spacer(Modifier.height(appGapDp(40.dp)))
                }
            }
        }
    }
}

