package com.ironlog.app.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ironlog.app.data.repository.ImportExportRepository
import com.ironlog.app.data.repository.ImportPreview
import com.ironlog.app.data.repository.RestoreImpact
import com.ironlog.app.data.repository.RestoreSelection
import com.ironlog.app.data.repository.selectRestorePayload
import com.ironlog.app.data.repository.canConfirmRestore
import com.ironlog.app.ui.context.useTheme
import androidx.compose.ui.text.style.TextAlign
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.ironlog.app.services.BackupRestoreWorker

/** Every full-backup entry point shares the same consent and awaited transaction. */
@Composable
fun BackupRestoreDialog(
    payload: String,
    repository: ImportExportRepository,
    onDismiss: () -> Unit,
    trustedRecoveryFile: java.io.File? = null,
    mergeOnly: Boolean = false,
    onComplete: (ImportPreview) -> Unit,
) {
    val colors = useTheme()
    val context = LocalContext.current
    val manager = remember(context) { WorkManager.getInstance(context) }
    var jobId by remember { mutableStateOf<java.util.UUID?>(null) }
    val job by remember(jobId) {
        jobId?.let(manager::getWorkInfoByIdFlow) ?: kotlinx.coroutines.flow.flowOf<WorkInfo?>(null)
    }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var mode by remember(payload) { mutableStateOf("merge") }
    var keepExistingCardio by remember(payload) { mutableStateOf(false) }
    var selection by remember(payload) { mutableStateOf(RestoreSelection.ALL) }
    var selectedPayload by remember(payload) { mutableStateOf<String?>(null) }
    var impact by remember(payload) { mutableStateOf<RestoreImpact?>(null) }
    var error by remember(payload) { mutableStateOf<String?>(null) }
    var confirmation by remember(payload) { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    fun selectMode(value: String) {
        if (working || value == mode) return
        impact = null
        confirmation = ""
        mode = value
    }
    LaunchedEffect(payload, mode, selection, keepExistingCardio) {
        impact = null
        error = null
        selectedPayload = null
        runCatching {
            val source = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                selectRestorePayload(payload, selection)
            }
            source to repository.previewRestore(source, mode, keepExistingCardio)
        }.onSuccess { (source, checked) ->
            selectedPayload = source
            impact = checked
        }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                error = it.message ?: "Could not read backup"
            }
    }
    LaunchedEffect(job) {
        val info = job ?: return@LaunchedEffect
        when (info.state) {
            WorkInfo.State.SUCCEEDED -> {
                working = false
                jobId = null
                onComplete(BackupRestoreWorker.summary(info.outputData))
            }
            WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                working = false
                jobId = null
                error = info.outputData.getString("error") ?: "Restore stopped."
            }
            else -> Unit
        }
    }
    AlertDialog(
        onDismissRequest = { if (!working || jobId != null) onDismiss() },
        containerColor = colors.card,
        title = { Text("Restore backup", color = colors.text) },
        text = {
            Column(
                Modifier.selectableGroup().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (trustedRecoveryFile == null && !mergeOnly) {
                    Text("Data to restore", color = colors.text)
                    RestoreSelection.entries.forEach { option ->
                        val chosen = selection == option
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                selected = chosen,
                                enabled = !working,
                                role = Role.RadioButton,
                                onClick = {
                                    if (selection != option) {
                                        impact = null
                                        selection = option
                                        if (option != RestoreSelection.ALL) mode = "merge"
                                    }
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = chosen, onClick = null, enabled = !working)
                            Text(option.label, color = colors.text, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
                val modes = if (!mergeOnly && selection == RestoreSelection.ALL) listOf(
                    "merge" to "Merge · keep other saved data",
                    "replace" to "Replace · remove data absent from backup",
                ) else listOf("merge" to "Merge · keep other saved data")
                modes.forEach { (value, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = mode == value,
                                enabled = !working,
                                role = Role.RadioButton,
                                onClick = { selectMode(value) },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = mode == value, onClick = null, enabled = !working)
                        Text(label, color = colors.text, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                if (mode == "merge" && selection != RestoreSelection.TRAINING) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keepExistingCardio, {
                            impact = null
                            keepExistingCardio = it
                        }, enabled = !working)
                        Text("Keep existing cardio with matching activity IDs", color = colors.text)
                    }
                }
                Text(if (mode == "merge") "Matching stable IDs are updated. Other saved rows stay."
                    else "Plans, workouts, measurements, photo records and settings absent from this backup will be removed. A private recovery snapshot is saved before replacement.", color = colors.subtext)
                if (trustedRecoveryFile != null) Text("Private recovery snapshot: its saved local image copies will also be restored.", color = colors.text)
                if (working) Text(
                    job?.progress?.getString("phase") ?: "Preparing restore…",
                    color = colors.text,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                val preview = impact?.preview
                if (preview == null && error == null) Text("Checking backup…", color = colors.subtext)
                preview?.let {
                    if (it.counts.cardioSessions > 0) Text(
                        "${it.counts.cardioSessions} cardio activities · ${it.counts.cardioPoints} GPS points",
                        color = colors.text,
                    )
                    Text("Ready: ${it.workouts} workouts · ${it.plans} plans · ${it.sets} sets · ${it.bodyMeasurements} measurements", color = colors.text)
                    it.errors.forEach { message -> Text(message, color = colors.danger) }
                    it.warnings.forEach { message -> Text(message, color = colors.subtext) }
                    if (mode == "replace") {
                        Text(impact!!.removed.entries.joinToString("\n", prefix = "Rows removed:\n") { (domain, count) ->
                            "${domain.replace('_', ' ')}: $count"
                        }.takeIf { impact!!.removed.isNotEmpty() } ?: "No unique rows will be removed.", color = colors.text)
                        if (!it.replacementSafe) Text("Replacement is blocked for this backup. Review warnings or use Merge.", color = colors.danger)
                        OutlinedTextField(confirmation, { confirmation = it }, label = { Text("Type REPLACE") }, singleLine = true, enabled = !working, modifier = Modifier.fillMaxWidth())
                    }
                }
                error?.let {
                    Text(it, color = colors.danger, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !working && canConfirmRestore(impact, mode, confirmation),
                onClick = {
                    val selected = impact ?: return@TextButton
                    val source = selectedPayload ?: return@TextButton
                    if (working || !canConfirmRestore(selected, mode, confirmation)) return@TextButton
                    working = true
                    scope.launch {
                        try {
                            jobId = BackupRestoreWorker.enqueue(context, source, selected, trustedRecoveryFile, keepExistingCardio)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "Could not queue restore."
                            working = false
                        }
                    }
                },
            ) { Text(if (working) "Restoring…" else if (mode == "merge") "Merge backup" else "Replace data", textAlign = TextAlign.Center) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !working || jobId != null) {
                Text(if (working) "Run in background" else "Cancel", textAlign = TextAlign.Center)
            }
        },
    )
}

@Composable
internal fun BackgroundRestoreStatus() {
    val context = LocalContext.current
    val manager = remember(context) { WorkManager.getInstance(context) }
    val jobs by remember(manager) {
        manager.getWorkInfosForUniqueWorkFlow(BackupRestoreWorker.WORK_NAME)
    }.collectAsState(initial = emptyList())
    val job = jobs.firstOrNull { !it.state.isFinished } ?: jobs.singleOrNull() ?: return
    val message = when (job.state) {
        WorkInfo.State.RUNNING -> job.progress.getString("phase") ?: "Restoring backup…"
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> "Restore queued"
        WorkInfo.State.SUCCEEDED -> "Backup restored"
        WorkInfo.State.FAILED -> job.outputData.getString("error") ?: "Restore failed"
        WorkInfo.State.CANCELLED -> "Restore stopped"
    }
    val scope = rememberCoroutineScope()
    var stopping by remember(job.id) { mutableStateOf(false) }
    Column {
        Text(if (stopping && !job.state.isFinished) "Stopping restore…" else message,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (!job.state.isFinished) TextButton(
            enabled = !stopping,
            onClick = {
                scope.launch {
                    stopping = runCatching { BackupRestoreWorker.requestStop(context, job.id) }.isSuccess
                }
            },
        ) { Text("Stop restore") }
    }
}
