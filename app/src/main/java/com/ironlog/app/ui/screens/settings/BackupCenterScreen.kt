package com.ironlog.app.ui.screens.settings

import com.ironlog.app.data.export.readUtf8Document
import com.ironlog.app.data.export.MAX_JSON_BACKUP_DOCUMENT_BYTES

import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.style.TextAlign
import com.ironlog.app.ui.theme.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.ImportExportRepository
import com.ironlog.app.services.AutoBackupMutationCoordinator
import com.ironlog.app.services.AUTO_BACKUP_ERROR_KEY
import com.ironlog.app.services.autoBackupErrorMessage
import com.ironlog.app.services.BackupScheduler
import com.ironlog.app.services.WorkoutNotificationBridge
import com.ironlog.app.services.commitBackupArtifactWithCleanup
import com.ironlog.app.ui.components.ScreenHeader
import com.ironlog.app.ui.components.IronLogSwitch
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import java.io.File

@Composable
fun BackupCenterScreen(
    onBack: () -> Unit = {},
    onOpenDataPortability: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    repo: SettingsRepository = SettingsRepository(),
    importRepo: ImportExportRepository = ImportExportRepository(),
    onOpenRestoreData: (() -> Unit)? = null,
    onRestoreComplete: () -> Unit = {},
) {
    val c = useTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var passphraseConfirmation by remember { mutableStateOf("") }
    var encrypting by remember { mutableStateOf(false) }
    var backupFiles by remember { mutableStateOf(listOf<File>()) }
    var pendingRestore by remember { mutableStateOf<LocalBackupPreview?>(null) }
    var restoreCount by remember { mutableStateOf(0) }
    var encryptedStatus by remember { mutableStateOf("") }
    var autoBackupEnabled by remember { mutableStateOf(false) }
    val autoBackupErrors by remember(repo) { repo.observeStrings(setOf(AUTO_BACKUP_ERROR_KEY)) }
        .collectAsState(initial = emptyMap())
    var backupHour by remember { mutableStateOf("03") }
    var backupMinute by remember { mutableStateOf("00") }
    var retentionCount by remember { mutableStateOf("14") }
    var encryptedSnapshotPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSavePath by rememberSaveable { mutableStateOf<String?>(null) }
    var savingDocument by remember { mutableStateOf(false) }
    val saveEncryptedDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val sourcePath = pendingSavePath
        pendingSavePath = null
        if (uri != null && sourcePath != null) scope.launch {
            savingDocument = true
            try {
                withContext(Dispatchers.IO) {
                    File(sourcePath).inputStream().use { input ->
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "Document could not be opened for writing." }
                            .use { output -> input.copyTo(output) }
                    }
                }
                encryptedStatus = "Encrypted snapshot saved to your selected document. Keep your passphrase separately."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { encryptedStatus = "Could not save document: ${error.message}. The local snapshot is still available." }
            finally { savingDocument = false }
        }
    }

    suspend fun restoreAutoBackupUiState(requestToken: Long): Boolean {
        if (!AutoBackupMutationCoordinator.isCurrent(requestToken)) return false
        var restored = false
        val readApplied = withContext(Dispatchers.IO) {
            AutoBackupMutationCoordinator.runIfCurrent(requestToken) {
                restored = repo.getBoolean("auto_backup_enabled", false)
            }
        }
        if (!readApplied || !AutoBackupMutationCoordinator.isCurrent(requestToken)) return false
        autoBackupEnabled = restored
        return true
    }

    fun submitAutoBackupMutation(
        enabled: Boolean,
        hour: Int,
        minute: Int,
        retention: Int,
        successMessage: String,
    ) {
        // This function is invoked directly from the UI event. Issue the token and enter the
        // durable context before returning so disposal cannot invalidate the older writer while
        // also preventing the newest request from ever starting.
        val requestToken = AutoBackupMutationCoordinator.issueToken()
        val normalizedHour = hour.coerceIn(0, 23)
        val normalizedMinute = minute.coerceIn(0, 59)
        val normalizedRetention = retention.coerceIn(1, 60)
        val normalizedHourText = normalizedHour.toString().padStart(2, '0')
        val normalizedMinuteText = normalizedMinute.toString().padStart(2, '0')
        backupHour = normalizedHourText
        backupMinute = normalizedMinuteText
        retentionCount = normalizedRetention.toString()
        autoBackupEnabled = enabled
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val applied = withContext(Dispatchers.IO + NonCancellable) {
                    AutoBackupMutationCoordinator.runIfCurrent(requestToken) {
                        repo.setString("auto_backup_hour", normalizedHourText)
                        repo.setString("auto_backup_minute", normalizedMinuteText)
                        repo.setSetting("auto_backup_retention", normalizedRetention, "number")
                        repo.setBoolean("auto_backup_enabled", enabled)
                        BackupScheduler.reconcile(context, repo)
                        if (!enabled) {
                            try {
                                WorkoutNotificationBridge.cancelReminderAfterDataMutation(context)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                Timber.w(error, "Could not dismiss a stale backup reminder")
                            }
                        }
                    }
                }
                if (!applied ||
                    !AutoBackupMutationCoordinator.isCurrent(requestToken)
                ) return@launch
                val restored = restoreAutoBackupUiState(requestToken)
                if (restored && AutoBackupMutationCoordinator.isCurrent(requestToken)) {
                    status = successMessage
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!AutoBackupMutationCoordinator.isCurrent(requestToken)) return@launch
                val restored = try {
                    restoreAutoBackupUiState(requestToken)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (restoreError: Exception) {
                    Timber.w(restoreError, "Could not restore auto-backup UI")
                    false
                }
                if (restored && AutoBackupMutationCoordinator.isCurrent(requestToken)) {
                    status = "Could not update auto backup: ${error.message}"
                }
            }
        }
    }

    LaunchedEffect(restoreCount) {
        val loadToken = AutoBackupMutationCoordinator.currentToken()
        val restored = restoreAutoBackupUiState(loadToken)
        val loadedSchedule = withContext(Dispatchers.IO) {
            Triple(
                repo.getString("auto_backup_hour") ?: "03",
                repo.getString("auto_backup_minute") ?: "00",
                (repo.getSettingNumber("auto_backup_retention")?.toInt() ?: 14)
                    .coerceIn(1, 60),
            )
        }
        if (restored && AutoBackupMutationCoordinator.isCurrent(loadToken)) {
            backupHour = loadedSchedule.first
            backupMinute = loadedSchedule.second
            retentionCount = loadedSchedule.third.toString()
        }
        backupFiles = withContext(Dispatchers.IO) { discoverBackups(context) }
        if (encryptedSnapshotPath == null) encryptedSnapshotPath = withContext(Dispatchers.IO) {
            context.filesDir.listFiles().orEmpty()
                .filter { it.isFile && it.name.startsWith("ironlog_snapshot_encrypted_") && it.extension.equals("json", true) }
                .maxByOrNull { it.lastModified() }?.absolutePath
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(c.bg).settingsToolInsets(),
        contentPadding = settingsPagePadding,
        verticalArrangement = com.ironlog.app.ui.theme.appCardSpacedBy(settingsPageSectionGap),
    ) {
        item { ScreenHeader(title = "Backup center", onBack = onBack) }
        item { BackgroundRestoreStatus() }
        item {
            Text("Backup", color = c.accent, fontSize = IronLogType.eyebrow.fontSize.sp, fontWeight = FontWeight(IronLogType.eyebrow.fontWeight), letterSpacing = IronLogType.eyebrow.letterSpacing.sp)
            Text("Backup Center", color = c.text, fontSize = IronLogType.title.fontSize.sp, fontWeight = FontWeight(IronLogType.display.fontWeight), lineHeight = IronLogType.title.lineHeight.sp)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().appPadding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
                    Text("Use Data Portability for full JSON/CSV export and import.", color = c.subtext)
                    Button(onClick = onOpenDataPortability, modifier = Modifier.fillMaxWidth()) { Text("Open Data Portability", textAlign = TextAlign.Center) }
                    OutlinedButton(onClick = onOpenPrivacy, modifier = Modifier.fillMaxWidth()) { Text("Privacy", textAlign = TextAlign.Center) }
                    onOpenRestoreData?.let { open -> OutlinedButton(onClick = open, modifier = Modifier.fillMaxWidth()) { Text("Restore encrypted snapshot", textAlign = TextAlign.Center) } }
                    Row(Modifier.fillMaxWidth().appPadding(top = 8.dp), horizontalArrangement = appSpacedBy(12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("Auto Backup", color = c.text, modifier = Modifier.weight(1f))
                        IronLogSwitch(
                            checked = autoBackupEnabled,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { contentDescription = "Auto backup" },
                            onCheckedChange = { enabled ->
                                val h = backupHour.toIntOrNull()?.coerceIn(0, 23) ?: 2
                                val m = backupMinute.toIntOrNull()?.coerceIn(0, 59) ?: 0
                                val keep = retentionCount.toIntOrNull()?.coerceIn(1, 60) ?: 14
                                submitAutoBackupMutation(
                                    enabled = enabled,
                                    hour = h,
                                    minute = m,
                                    retention = keep,
                                    successMessage = if (enabled) {
                                        "Auto backup scheduled daily at ${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}."
                                    } else {
                                        "Auto backup disabled."
                                    },
                                )
                            },
                        )
                    }
                    Text("Saved inside IronLog on this phone only. Uninstalling or losing the phone removes these copies. Save an encrypted snapshot to a file to keep one elsewhere.", color = c.subtext)
                    autoBackupErrorMessage(autoBackupErrors[AUTO_BACKUP_ERROR_KEY])?.let { message ->
                        Text(message, color = c.subtext)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = appSpacedBy(8.dp)) {
                        OutlinedTextField(
                            value = backupHour,
                            onValueChange = { backupHour = it.filter(Char::isDigit).take(2) },
                            label = { Text("Hour (0-23)") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = backupMinute,
                            onValueChange = { backupMinute = it.filter(Char::isDigit).take(2) },
                            label = { Text("Minute (0-59)") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedTextField(
                        value = retentionCount,
                        onValueChange = { retentionCount = it.filter(Char::isDigit).take(2) },
                        label = { Text("Retention (keep N auto backups)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = {
                        val h = backupHour.toIntOrNull()?.coerceIn(0, 23) ?: 2
                        val m = backupMinute.toIntOrNull()?.coerceIn(0, 59) ?: 0
                        val keep = retentionCount.toIntOrNull()?.coerceIn(1, 60) ?: 14
                        submitAutoBackupMutation(
                            enabled = autoBackupEnabled,
                            hour = h,
                            minute = m,
                            retention = keep,
                            successMessage = if (autoBackupEnabled) {
                                "Auto backup updated: ${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}, keep last $keep."
                            } else {
                                "Backup settings saved. Enable Auto Backup to schedule."
                            },
                        )
                    }) { Text("Save Backup Schedule", textAlign = TextAlign.Center) }
                    Text("Encrypted snapshot", color = c.text, modifier = Modifier.appPadding(top = 8.dp))
                    Text("Remember this passphrase. It is not saved, and cannot be recovered by IronLog. Images are not included in JSON exports.", color = c.subtext)
                    OutlinedTextField(passphrase, { passphrase = it }, label = { Text("New backup passphrase") }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), enabled = !encrypting,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(passphraseConfirmation, { passphraseConfirmation = it }, label = { Text("Confirm backup passphrase") }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), enabled = !encrypting,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    Button(enabled = !encrypting && !savingDocument && passphrase.length >= 8 && passphrase == passphraseConfirmation, onClick = {
                        if (encrypting || passphrase.length < 8 || passphrase != passphraseConfirmation) return@Button
                        val phrase = passphrase
                        val confirmed = passphraseConfirmation
                        encrypting = true
                        scope.launch {
                            try {
                                // Export is IO and PBKDF2 is CPU work. Both remain cancellable until
                                // the encrypted artifact is ready to enter its durable commit boundary.
                                val exported = withContext(Dispatchers.IO) {
                                    importRepo.exportDatabase().toString()
                                }
                                val encrypted = withContext(Dispatchers.Default) {
                                    com.ironlog.app.data.repository.EncryptedBackupCodec.encrypt(
                                        exported,
                                        phrase,
                                        confirmed,
                                    )
                                }
                                val encryptedBytes = withContext(Dispatchers.Default) {
                                    encrypted.toByteArray(Charsets.UTF_8).also { validateEncryptedBackupSize(it.size.toLong()) }
                                }
                                val name = commitBackupArtifactWithCleanup(
                                    commit = {
                                        val out = File(
                                            context.filesDir,
                                            "ironlog_snapshot_encrypted_${System.currentTimeMillis()}.json",
                                        )
                                        out.writeBytes(encryptedBytes)
                                        repo.setString(
                                            "last_successful_backup_ms",
                                            System.currentTimeMillis().toString(),
                                        )
                                        out.name
                                    },
                                    cleanup = {
                                        WorkoutNotificationBridge
                                            .cancelReminderAfterDataMutation(context)
                                    },
                                    onCleanupFailure = { error ->
                                        Timber.w(
                                            error,
                                            "Could not dismiss a stale reminder after backup commit",
                                        )
                                    },
                                )
                                encryptedStatus = "Encrypted snapshot saved: $name"
                                encryptedSnapshotPath = File(context.filesDir, name).absolutePath
                                passphrase = ""
                                passphraseConfirmation = ""
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                encryptedStatus = "Encrypted snapshot failed: ${error.message}"
                            } finally {
                                encrypting = false
                            }
                        }
                    }) { Text(if (encrypting) "Encrypting…" else "Create Encrypted Snapshot", textAlign = TextAlign.Center) }
                    encryptedSnapshotPath?.let { path -> Text("Local encrypted snapshot: ${File(path).name}", color = c.subtext, fontSize = IronLogType.meta.fontSize.sp) }
                    if (encryptedSnapshotPath != null) Button(
                        enabled = !encrypting && !savingDocument,
                        onClick = {
                            val path = encryptedSnapshotPath ?: return@Button
                            pendingSavePath = path
                            saveEncryptedDocument.launch(File(path).name)
                        },
                    ) { Text(if (savingDocument) "Saving document…" else "Save encrypted snapshot to file", textAlign = TextAlign.Center) }
                    if (encryptedStatus.isNotBlank()) {
                        Text(encryptedStatus, color = c.accent, fontSize = IronLogType.meta.fontSize.sp)
                    }
                    Button(onClick = {
                        scope.launch {
                            backupFiles = withContext(Dispatchers.IO) { discoverBackups(context) }
                            val latest = backupFiles.firstOrNull()
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    require(latest != null) { "No local backup found." }
                                    val checked = importRepo.previewImportPayload(latest.inputStream().use { readUtf8Document(it, MAX_JSON_BACKUP_DOCUMENT_BYTES, "Backup") })
                                    require(checked.valid) { checked.reason ?: "Invalid backup" }
                                    "Verified ${latest.name}: ${checked.workouts} workouts, ${checked.sets} sets." +
                                        if (!checked.replacementSafe) " Merge only; orphan rows excluded." else ""
                                }
                            }
                            repo.setString("last_backup_health", if (result.isSuccess) "verified ${latest?.name}" else "failed")
                            status = result.getOrElse { "Validation failed: ${it.message}" }
                        }
                    }) { Text("Validate latest JSON backup", textAlign = TextAlign.Center) }
                    if (status.isNotBlank()) Text(status, color = c.accent, fontSize = IronLogType.meta.fontSize.sp)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().appPadding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
                    Text("Restore Local Backup", color = c.text, fontSize = IronLogType.section.fontSize.sp)
                    LocalBackupPicker(backupFiles, { file -> buildBackupPreview(file, importRepo) }) { pendingRestore = it }
                }
            }
        }
    }

    val selected = pendingRestore
    val payload = selected?.payload
    if (selected != null && payload != null) {
        BackupRestoreDialog(
            payload, importRepo, onDismiss = { pendingRestore = null },
            trustedRecoveryFile = selected.file.takeIf { it.parentFile == File(context.filesDir, "restore-recovery") },
        ) { result ->
            pendingRestore = null
            restoreCount++
            status = "Restored ${result.workouts} workouts." + if (result.recoverySnapshot != null) " Pre-restore recovery snapshot saved." else ""
            onRestoreComplete()
        }
    }
}


internal class LocalBackupPreview(val file: File, val payload: String?, val details: String)

@Composable
internal fun LocalBackupPicker(
    files: List<File>, load: suspend (File) -> LocalBackupPreview, onRestore: (LocalBackupPreview) -> Unit,
) {
    val c = useTheme()
    var selectedFile by remember { mutableStateOf<File?>(null) }
    var selectionCount by remember { mutableStateOf(0) }
    var preview by remember { mutableStateOf<LocalBackupPreview?>(null) }

    LaunchedEffect(selectedFile, selectionCount) {
        val source = selectedFile ?: return@LaunchedEffect
        preview = try {
            withContext(Dispatchers.IO) { load(source) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            LocalBackupPreview(source, null, "Preview failed: ${error.message}")
        }
    }

    if (files.isEmpty()) {
        Text("No local backup JSON files found in app storage.", color = c.muted)
    } else {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
            items(files, key = { it.absolutePath }) { file ->
                TextButton(onClick = {
                    preview = null
                    selectedFile = file
                    selectionCount++
                }) {
                    Text(file.name, color = if (selectedFile == file) c.accent else c.text)
                }
            }
        }
    }
    val selected = selectedFile
    val matchingPreview = preview?.takeIf { it.file == selected && it.file in files }
    val details = when {
        selected == null -> "No backup selected."
        selected !in files -> "The selected backup is unavailable."
        else -> matchingPreview?.details ?: "Loading preview…"
    }
    Text(details, color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
    Button(
        enabled = matchingPreview?.payload != null,
        onClick = { matchingPreview?.takeIf { it.payload != null }?.let(onRestore) },
    ) { Text("Restore Selected Backup", textAlign = TextAlign.Center) }
}

private fun buildBackupPreview(file: File, importRepo: ImportExportRepository): LocalBackupPreview {
    val text = file.inputStream().use { readUtf8Document(it, MAX_JSON_BACKUP_DOCUMENT_BYTES, "Backup") }
    val checked = importRepo.previewImportPayload(text)
    val details = if (checked.valid) {
        "${file.name}\n${checked.workouts} workouts · ${checked.plans} plans · ${checked.sets} sets\n${checked.warnings.joinToString("\n")}"
    } else {
        "Invalid backup: ${checked.reason}"
    }
    return LocalBackupPreview(file, text.takeIf { checked.valid }, details)
}


private fun discoverBackups(context: android.content.Context): List<File> {
    val root = context.filesDir
    val autoDir = File(root, "backups")
    val recoveryDir = File(root, "restore-recovery")
    val exportDir = File(root, "exports")
    val files = (root.listFiles().orEmpty().toList() + autoDir.listFiles().orEmpty().toList() + recoveryDir.listFiles().orEmpty().toList() + exportDir.listFiles().orEmpty().toList())
        .filter { it.isFile && it.name.startsWith("ironlog_backup_") && it.extension.equals("json", ignoreCase = true) }
    return files.sortedByDescending { it.lastModified() }
}

