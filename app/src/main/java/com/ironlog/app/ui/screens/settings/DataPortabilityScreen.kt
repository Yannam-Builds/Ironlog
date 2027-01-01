package com.ironlog.app.ui.screens.settings

import com.ironlog.app.data.export.readUtf8Document
import com.ironlog.app.data.export.MAX_JSON_BACKUP_DOCUMENT_BYTES
import com.ironlog.app.data.export.WorkoutCsvCodec

import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.text.style.TextAlign
import com.ironlog.app.ui.theme.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ironlog.app.data.repository.ExerciseRepository
import com.ironlog.app.data.model.CompletedExerciseInput
import com.ironlog.app.data.model.CreateCompletedWorkoutInput
import com.ironlog.app.data.model.SetInput
import com.ironlog.app.data.objectbox.AppSettingEntity
import com.ironlog.app.data.objectbox.ObjectBox
import com.ironlog.app.data.repository.ImportExportRepository
import com.ironlog.app.data.repository.WorkoutRepository
import com.ironlog.app.ui.components.ScreenHeader
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.util.FuzzyExerciseMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val SOURCE_FORMATS = listOf(
    "ironlog_json"   to "IronLog Backup",
    "strong_csv"     to "Strong CSV",
    "hevy_csv"       to "Hevy CSV",
    "openweight_json" to "OpenWeight JSON",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataPortabilityScreen(
    sourceHint: String = "ironlog_json",
    onBack: () -> Unit = {},
    onRestoreComplete: () -> Unit = {},
    repo: WorkoutRepository = WorkoutRepository(),
    importExportRepo: ImportExportRepository = ImportExportRepository(),
    onOpenBackupCenter: (() -> Unit)? = null,
    onOpenRestoreData: (() -> Unit)? = null,
) {
    val c = useTheme()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedSource by remember { mutableStateOf(sourceHint.ifBlank { "ironlog_json" }) }
    var sourceWeightUnit by remember { mutableStateOf("kg") }
    var pickedFileText by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<CsvPreview?>(null) }
    var status by remember { mutableStateOf("") }
    var isWorking by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    val previewRequests = remember { ImportPreviewRequests() }

    val importFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || isWorking) return@rememberLauncherForActivityResult
        val request = previewRequests.begin(selectedSource, sourceWeightUnit)
        isWorking = true
        pickedFileText = ""
        preview = null
        status = "Reading file…"
        scope.launch {
            try {
                val (text, pv) = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
                    val text = requireNotNull(ctx.contentResolver.openInputStream(uri)).use {
                        if (request.source == "ironlog_json") com.ironlog.app.data.export.BackupArchive.readLegacyOrArchive(it)
                    else readUtf8Document(it, if (request.source.endsWith("_csv")) WorkoutCsvCodec.MAX_BYTES else MAX_JSON_BACKUP_DOCUMENT_BYTES, "Import file")
                    }
                    text to buildImportPreview(text, request.source, request.weightUnit)
                }
                if (previewRequests.isCurrent(request, selectedSource, sourceWeightUnit)) {
                    pickedFileText = text; preview = pv; status = ""
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (previewRequests.isCurrent(request, selectedSource, sourceWeightUnit)) status = "Could not read file: ${e.message}"
            } finally {
                if (previewRequests.owns(request)) isWorking = false
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(c.bg).settingsToolInsets(),
        contentPadding = settingsPagePadding,
        verticalArrangement = com.ironlog.app.ui.theme.appCardSpacedBy(settingsPageSectionGap),
    ) {
        item { ScreenHeader(title = "Data portability", onBack = onBack) }
        if (onOpenBackupCenter != null || onOpenRestoreData != null) item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().appPadding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
                    Text("Backup & restore", color = c.text, fontWeight = FontWeight.Bold)
                    Text("Schedule local backups, save an encrypted snapshot to a file, or restore a saved snapshot.", color = c.subtext)
                    onOpenBackupCenter?.let { open -> Button(onClick = open, enabled = !isWorking) { Text("Open Backup Center", textAlign = TextAlign.Center) } }
                    onOpenRestoreData?.let { open -> Button(onClick = open, enabled = !isWorking) { Text("Restore encrypted snapshot", textAlign = TextAlign.Center) } }
                }
            }
        }

        // ── EXPORT ────────────────────────────────────────────────────────────
        item {
            Text("Export", color = c.accent, fontSize = IronLogType.eyebrow.fontSize.sp,
                fontWeight = FontWeight(IronLogType.eyebrow.fontWeight), letterSpacing = IronLogType.eyebrow.letterSpacing.sp)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().appPadding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
                    Text("Share a backup archive for GPS and training data, JSON for compatibility, or CSV for spreadsheets.",
                        color = c.subtext, fontSize = IronLogType.body.fontSize.sp)
                    Button(
                        enabled = !isWorking,
                        onClick = {
                            isWorking = true
                            scope.launch {
                                try {
                                    val archive = withContext(Dispatchers.IO) {
                                        val directory = File(ctx.filesDir, "exports").apply { mkdirs() }
                                        val output = File(directory, "ironlog_backup_" + java.util.UUID.randomUUID() + ".ironlog")
                                        try {
                                            val payload = importExportRepo.exportDatabase()
                                            output.outputStream().use { com.ironlog.app.data.export.BackupArchive.write(payload, it) }
                                            output
                                        } catch (failure: Throwable) {
                                            output.delete()
                                            throw failure
                                        }
                                    }
                                    shareFile(ctx, archive, "application/zip")
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    status = "Export failed: " + (failure.message ?: "Could not write archive")
                                } finally {
                                    isWorking = false
                                }
                            }
                        },
                    ) { Text("Share backup archive", textAlign = TextAlign.Center) }
                    Row(horizontalArrangement = appSpacedBy(8.dp)) {
                        Button(
                            onClick = {
                                isWorking = true
                                scope.launch(com.ironlog.app.data.objectbox.DatabaseIo) {
                                    val res = runCatching { buildJsonExportFile(ctx, importExportRepo) }
                                    withContext(Dispatchers.Main) {
                                        isWorking = false
                                        res.onSuccess { f ->
                                            runCatching { shareFile(ctx, f, "application/json") }
                                                .onFailure { e -> status = "Share failed: ${e.message}" }
                                        }.onFailure { status = "Export failed: ${it.message}" }
                                    }
                                }
                            },
                            enabled = !isWorking,
                        ) { Text("Share JSON", textAlign = TextAlign.Center) }
                        Button(
                            onClick = {
                                isWorking = true
                                scope.launch(com.ironlog.app.data.objectbox.DatabaseIo) {
                                    val res = runCatching { buildCsvExportFile(ctx, repo) }
                                    withContext(Dispatchers.Main) {
                                        isWorking = false
                                        res.onSuccess { f ->
                                            runCatching { shareFile(ctx, f, "text/csv") }
                                                .onFailure { e -> status = "Share failed: ${e.message}" }
                                        }.onFailure { status = "Export failed: ${it.message}" }
                                    }
                                }
                            },
                            enabled = !isWorking,
                        ) { Text("Share CSV", textAlign = TextAlign.Center) }
                    }
                    Text(
                        "ℹ Progress photos are not included — re-link them manually if restoring to a new device.",
                        color = c.muted,
                        fontSize = IronLogType.meta.fontSize.sp,
                    )
                }
            }
        }

        // ── IMPORT ────────────────────────────────────────────────────────────
        item {
            Text("Import", color = c.accent, fontSize = IronLogType.eyebrow.fontSize.sp,
                fontWeight = FontWeight(IronLogType.eyebrow.fontWeight), letterSpacing = IronLogType.eyebrow.letterSpacing.sp)
        }
        item {
            Text("Choose your source format, then pick the file. A preview appears before anything is written.",
                color = c.subtext, fontSize = IronLogType.body.fontSize.sp)
        }
        item {
            FlowRow(horizontalArrangement = appSpacedBy(8.dp), verticalArrangement = appSpacedBy(8.dp)) {
                SOURCE_FORMATS.forEach { (id, label) ->
                    val sel = selectedSource == id
                    Text(
                        label,
                        color = if (sel) c.accent else c.muted,
                        fontSize = IronLogType.meta.fontSize.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .background(if (sel) c.accentSoft else c.card)
                            .border(1.dp, if (sel) c.accentBorder else c.cardBorder, RoundedCornerShape(50.dp))
                            .clickable(enabled = !isWorking) { previewRequests.invalidate(); selectedSource = id; preview = null; pickedFileText = ""; status = "" }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }
        if (selectedSource.endsWith("_csv")) item {
            CsvWeightUnitSelector(sourceWeightUnit, !isWorking) { unit ->
                sourceWeightUnit = unit
                preview = null
                val selectedText = pickedFileText
                val request = previewRequests.begin(selectedSource, unit)
                if (selectedText.isNotBlank()) {
                    isWorking = true
                    scope.launch {
                        try {
                            val pv = withContext(com.ironlog.app.data.objectbox.DatabaseIo) { buildImportPreview(selectedText, request.source, request.weightUnit) }
                            if (previewRequests.isCurrent(request, selectedSource, sourceWeightUnit)) preview = pv
                        } finally { if (previewRequests.owns(request)) isWorking = false }
                    }
                }
            }
        }
        item {
            Button(
                onClick = {
                    val mime = if (selectedSource.endsWith("_json"))
                        arrayOf("application/json", "text/plain", "*/*")
                    else
                        arrayOf("text/comma-separated-values", "text/csv", "text/plain", "*/*")
                    importFilePicker.launch(mime)
                },
                enabled = !isWorking,
            ) { Text("Pick File", textAlign = TextAlign.Center) }
        }

        // Preview card
        preview?.let { pv ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = c.card), border = BorderStroke(1.dp, c.cardBorder)) {
                    Column(Modifier.fillMaxWidth().appPadding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
                        Text("Preview", color = c.text, fontSize = IronLogType.section.fontSize.sp, fontWeight = FontWeight.Bold)
                        Text("${pv.validRows} rows ready", color = c.subtext)
                        if (pv.domainCounts.isNotEmpty())
                            Text(pv.domainCounts.entries.joinToString("  ·  ") { "${it.key}: ${it.value}" },
                                color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                        pv.warnings.take(3).forEach { Text("⚠ $it", color = c.warning, fontSize = IronLogType.meta.fontSize.sp) }
                        pv.samples.forEach { Text(it, color = c.muted, fontSize = IronLogType.meta.fontSize.sp) }
                        if (pv.error != null) Text("Error: ${pv.error}", color = c.danger, fontSize = IronLogType.meta.fontSize.sp)
                    }
                }
            }
            item {
                Button(
                    onClick = { showConfirm = true },
                    enabled = pv.canImport && !isWorking,
                ) { Text(if (selectedSource == "ironlog_json") "Restore ${pv.validRows} rows" else "Import ${pv.validRows} rows", textAlign = TextAlign.Center) }
            }
        }

        if (status.isNotBlank()) item { Text(status, color = c.accent) }
    }

    if (showConfirm && selectedSource == "ironlog_json") {
        BackupRestoreDialog(pickedFileText, importExportRepo, onDismiss = { showConfirm = false }) { result ->
            showConfirm = false
            status = "Restored ${result.workouts} workouts and ${result.sets} sets." +
                if (result.recoverySnapshot != null) " Pre-restore snapshot saved in Backup Center." else ""
            preview = null
            pickedFileText = ""
            onRestoreComplete()
        }
    } else if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text(if (selectedSource == "ironlog_json") "Restore backup?" else "Import data?") },
            text = {
                Text(
                    if (selectedSource == "ironlog_json") {
                        "${preview?.validRows ?: 0} backup rows will be restored. Matching rows are updated by stable ID, so seeded exercises and repeated restores will not create duplicates."
                    } else {
                        "${preview?.validRows ?: 0} rows will be added. Importing the same file twice may create duplicates."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm = false
                    isWorking = true
                    val pv = preview ?: return@TextButton
                    val text = pickedFileText
                    val src = selectedSource
                    scope.launch(com.ironlog.app.data.objectbox.DatabaseIo) {
                        val replaceMode = false
                        val res = runCatching { importText(text, repo, importExportRepo, pv, src, replaceMode) }
                        withContext(Dispatchers.Main) {
                            status = res.fold(
                                {
                                    onRestoreComplete()
                                    if (src == "ironlog_json") "Restored $it rows." else "Imported $it rows."
                                },
                                { "Failed: ${it.message}" },
                            )
                            isWorking = false; preview = null; pickedFileText = ""
                        }
                    }
                }) { Text(if (selectedSource == "ironlog_json") "Restore" else "Import", textAlign = TextAlign.Center) }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Cancel", textAlign = TextAlign.Center) } },
        )
    }
}

private fun shareFile(context: android.content.Context, file: File, mimeType: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, file.name))
}

private suspend fun buildJsonExportFile(context: android.content.Context, importExportRepo: ImportExportRepository): File {
    val out = importExportRepo.exportDatabase(binaryRoutes = false)
    val fn = "ironlog_backup_${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))}.json"
    val dir = File(context.filesDir, "exports").also { it.mkdirs() }
    return File(dir, fn).also {
        it.writeText(out.toString(2))
        com.ironlog.app.data.repository.SettingsRepository()
            .setString("last_successful_backup_ms", System.currentTimeMillis().toString())
    }
}

private suspend fun buildCsvExportFile(context: android.content.Context, repo: WorkoutRepository): File {
    val csv = WorkoutCsvCodec.encode(repo.completedHistorySnapshot())
    val filename = "ironlog_export_${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))}.csv"
    val directory = File(context.cacheDir, "exports").also { it.mkdirs() }
    return File(directory, filename).also { it.writeText(csv) }
}

internal data class CsvPreview(
    val validRows: Int,
    val samples: List<String>,
    val error: String?,
    val domainCounts: Map<String, Int> = emptyMap(),
    val warnings: List<String> = emptyList(),
    val backupPreview: Boolean = false,
    val sourceWeightUnit: String = "kg",
)

internal fun buildImportPreview(text: String, sourceHint: String, sourceWeightUnit: String = "kg"): CsvPreview {
    return when (sourceHint.lowercase()) {
        "ironlog_json" -> buildIronlogBackupPreview(text)
        "openweight_json" -> buildOpenWeightPreview(text)
        "hevy_csv" -> buildWorkoutCsvPreview(text, sourceWeightUnit)
        else -> buildWorkoutCsvPreview(text, sourceWeightUnit)
    }
}

private fun buildIronlogBackupPreview(text: String): CsvPreview {
    val repo = ImportExportRepository()
    val p = repo.previewImportPayload(text)
    if (!p.valid) return CsvPreview(0, emptyList(), p.reason ?: "Invalid backup")
    val totalRows = listOf(
        p.counts.exercises,
        p.counts.exerciseMuscles,
        p.counts.plans,
        p.counts.planDays,
        p.counts.planExercises,
        p.counts.workouts,
        p.counts.workoutExercises,
        p.counts.sets,
        p.counts.bodyMeasurements,
        p.counts.progressPhotos,
        p.counts.settings,
        p.counts.athleteCalibrations,
        p.counts.gamificationProfiles,
        p.counts.ironLedgerEvents,
        p.counts.cardioSessions,
        p.counts.cardioPoints,
        p.counts.cardioEvents,
    ).sum()

    return CsvPreview(
        validRows = totalRows,
        backupPreview = true,
        samples = listOf("plans: ${p.plans}", "workouts: ${p.workouts}", "sets: ${p.sets}"),
        error = null,
        domainCounts = mapOf(
            "plans" to p.counts.plans,
            "workouts" to p.counts.workouts,
            "sets" to p.counts.sets,
            "body" to p.counts.bodyMeasurements,
            "cardio activities" to p.counts.cardioSessions,
            "GPS points" to p.counts.cardioPoints,
            "custom_exercises" to p.customExercises.size,
            "progress_photos" to p.counts.progressPhotos,
            "settings" to p.counts.settings,
            "exercise_muscles" to p.counts.exerciseMuscles,
            "athlete" to p.counts.athleteCalibrations,
            "ledger" to p.counts.gamificationProfiles + p.counts.ironLedgerEvents,
        ),
        warnings = p.warnings,
    )
}

private fun buildWorkoutCsvPreview(text: String, weightUnit: String): CsvPreview = try {
    val rows = WorkoutCsvCodec.parse(text, weightUnit).rows
    CsvPreview(rows.size, rows.take(3).map { "${it.exerciseName} - ${it.weight} x ${it.reps}" },
        if (rows.isEmpty()) "No performed sets found." else null,
        domainCounts = mapOf("workouts" to rows.map { it.sessionKey }.distinct().size,
            "exercises" to rows.map { "${it.sessionKey}|${it.exerciseRowKey ?: it.exerciseName}" }.distinct().size,
            "sets" to rows.size), sourceWeightUnit = weightUnit)
} catch (error: IllegalArgumentException) {
    CsvPreview(0, emptyList(), error.message ?: "Invalid CSV", sourceWeightUnit = weightUnit)
}

private fun buildOpenWeightPreview(text: String): CsvPreview {
    val payload = runCatching { JSONObject(text) }.getOrNull()
        ?: return CsvPreview(0, emptyList(), "OpenWeight payload must be valid JSON object")
    val workouts = payload.optJSONArray("workouts")
        ?: return CsvPreview(0, emptyList(), "OpenWeight JSON must contain 'workouts' array")

    var validWorkouts = 0
    var validExercises = 0
    var validSets = 0
    val samples = mutableListOf<String>()
    for (i in 0 until workouts.length()) {
        val w = workouts.optJSONObject(i) ?: continue
        val ex = w.optJSONArray("exercises") ?: continue
        var setsInWorkout = 0
        for (j in 0 until ex.length()) {
            val exObj = ex.optJSONObject(j) ?: continue
            val sets = exObj.optJSONArray("sets") ?: JSONArray()
            if (sets.length() > 0) {
                validExercises++
                setsInWorkout += sets.length()
            }
        }
        if (setsInWorkout > 0) {
            validWorkouts++
            validSets += setsInWorkout
            if (samples.size < 3) samples += "${w.optString("name", "Workout")} - exercises: ${ex.length()} - sets: $setsInWorkout"
        }
    }
    return CsvPreview(
        validRows = validWorkouts,
        samples = samples,
        error = if (validWorkouts == 0) "No valid workouts found in OpenWeight payload." else null,
        domainCounts = mapOf("workouts" to validWorkouts, "exercises" to validExercises, "sets" to validSets),
    )
}

internal suspend fun importText(text: String, repo: WorkoutRepository, importExportRepo: ImportExportRepository, preview: CsvPreview, sourceHint: String, replaceMode: Boolean): Int {
    require(!replaceMode || sourceHint.equals("ironlog_json", true)) {
        "CSV and third-party imports append history. Use a full IronLog backup for replacement."
    }
    val imported = when (sourceHint.lowercase()) {
        "ironlog_json" -> importIronlogBackup(text, importExportRepo, replaceMode)
        "openweight_json" -> importOpenWeight(text, repo, preview)
        "hevy_csv" -> importHevy(text, repo, preview)
        else -> importStrong(text, repo, preview)
    }
    if (imported > 0) markLedgerImportedHistory()
    return imported
}

private fun markLedgerImportedHistory() {
    ObjectBox.store.boxFor(AppSettingEntity::class.java).put(AppSettingEntity().apply {
        key = "ledger_imported_history"
        value = "true"
        valueType = "boolean"
        updatedAt = System.currentTimeMillis()
    })
}

private suspend fun importIronlogBackup(text: String, importExportRepo: ImportExportRepository, replaceMode: Boolean): Int {
    val result = importExportRepo.runConfirmedImport(text, mode = if (replaceMode) "replace" else "append")
    return result.counts.exercises +
        result.counts.exerciseMuscles +
        result.counts.plans +
        result.counts.planDays +
        result.counts.planExercises +
        result.counts.workouts +
        result.counts.workoutExercises +
        result.counts.sets +
        result.counts.bodyMeasurements +
        result.counts.progressPhotos +
        result.counts.settings +
        result.counts.athleteCalibrations +
        result.counts.gamificationProfiles +
        result.counts.ironLedgerEvents
}

internal val CsvPreview.canImport: Boolean
    get() = error == null && (validRows > 0 || backupPreview)

private suspend fun importStrong(text: String, repo: WorkoutRepository, preview: CsvPreview): Int = importWorkoutCsv(text, repo, preview)

private suspend fun importHevy(text: String, repo: WorkoutRepository, preview: CsvPreview): Int = importWorkoutCsv(text, repo, preview)

private suspend fun importWorkoutCsv(text: String, repo: WorkoutRepository, preview: CsvPreview): Int {
    require(preview.canImport) { preview.error ?: "No valid performed sets." }
    val rows = WorkoutCsvCodec.parse(text, preview.sourceWeightUnit).rows
    val catalog = ExerciseRepository().getEntitySnapshot()
    return repo.createCompletedWorkouts(buildWorkoutCsvInputs(rows, catalog)).size
}

internal fun buildWorkoutCsvInputs(
    rows: List<com.ironlog.app.data.export.WorkoutCsvRow>,
    catalog: List<com.ironlog.app.data.objectbox.ExerciseEntity>,
): List<CreateCompletedWorkoutInput> {
    val byId = catalog.associateBy { it.uid }
    val mapper = FuzzyExerciseMapper(catalog)
    return rows.groupBy { it.sessionKey }.values.map { session ->
        val first = session.first()
        val exercises = session.groupBy { "${it.exerciseRowKey ?: it.exerciseId ?: it.exerciseName}|${it.trackingType}" }.values.map { sets ->
            val row = sets.first()
            val matchedId = row.exerciseId?.takeIf { it in byId } ?: mapper.match(row.exerciseName)
            CompletedExerciseInput(exerciseId = matchedId, name = row.exerciseName,
                trackingType = row.trackingType, note = row.exerciseNote,
                sets = sets.map { SetInput(weight = it.weight, reps = it.reps, type = it.type,
                    restSeconds = it.restSeconds, rpe = it.rpe, rir = it.rir, notes = it.note) })
        }
        CreateCompletedWorkoutInput(name = first.workoutName, startedAt = first.startedAt,
            durationSeconds = first.durationSeconds, notes = first.workoutNote, exerciseData = exercises, imported = true)
    }
}

private suspend fun importOpenWeight(text: String, repo: WorkoutRepository, preview: CsvPreview): Int {
    require(preview.error == null) { preview.error ?: "Invalid OpenWeight JSON" }
    val payload = JSONObject(text)
    val workouts = payload.optJSONArray("workouts") ?: return 0
    var imported = 0
    val allExercises = ExerciseRepository().getEntitySnapshot()
    val mapper = FuzzyExerciseMapper(allExercises)
    for (i in 0 until workouts.length()) {
        val w = workouts.optJSONObject(i) ?: continue
        val exArr = w.optJSONArray("exercises") ?: continue
        val completed = mutableListOf<CompletedExerciseInput>()
        for (j in 0 until exArr.length()) {
            val ex = exArr.optJSONObject(j) ?: continue
            val name = ex.optString("name", "Exercise")
            val setsJson = ex.optJSONArray("sets") ?: JSONArray()
            val sets = mutableListOf<SetInput>()
            for (k in 0 until setsJson.length()) {
                val s = setsJson.optJSONObject(k) ?: continue
                val wt = s.optDouble("weight", Double.NaN)
                val rp = s.optDouble("reps", Double.NaN)
                if (wt.isNaN() || rp.isNaN()) continue
                sets += SetInput(weight = wt, reps = rp, restSeconds = s.optInt("restSeconds", 90))
            }
            if (sets.isNotEmpty()) {
                val matchedId = mapper.match(name)
                completed += CompletedExerciseInput(
                    exerciseId = matchedId,
                    name = if (matchedId != null) null else name,
                    sets = sets
                )
            }
        }
        if (completed.isEmpty()) continue
        repo.createCompletedWorkout(
            CreateCompletedWorkoutInput(
                name = w.optString("name", "OpenWeight Import"),
                startedAt = w.optLong("startedAt", System.currentTimeMillis()),
                durationSeconds = w.optInt("durationSeconds", 1800),
                exerciseData = completed,
                imported = true,
            )
        )
        imported++
    }
    return imported
}

private fun JSONArray.collectIds(field: String): Set<String> {
    val out = mutableSetOf<String>()
    for (i in 0 until length()) {
        val o = optJSONObject(i) ?: continue
        val id = o.optString(field)
        if (id.isNotBlank()) out += id
    }
    return out
}

private fun JSONArray.countMissingRef(refField: String, validIds: Set<String>): Int {
    var count = 0
    for (i in 0 until length()) {
        val o = optJSONObject(i) ?: continue
        val ref = o.optString(refField)
        if (ref.isNotBlank() && ref !in validIds) count++
    }
    return count
}

