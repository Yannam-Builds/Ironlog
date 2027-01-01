package com.ironlog.app.ui.screens.settings

import androidx.compose.runtime.mutableIntStateOf
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.style.TextAlign
import com.ironlog.app.ui.theme.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.data.repository.ImportExportRepository
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.ui.components.ScreenHeader
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Composable
fun RestoreDataScreen(
    onBack: () -> Unit = {},
    onOpenImportCenter: () -> Unit = {},
    onOpenBackupCenter: () -> Unit = {},
    onOpenDataPortability: (String) -> Unit = {},
    settingsRepository: SettingsRepository = SettingsRepository(),
    importExportRepository: ImportExportRepository = ImportExportRepository(),
    onRestoreComplete: () -> Unit = {},
) {
    val c = useTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backupHealth by remember { mutableStateOf("unknown") }
    var selectedSource by remember { mutableStateOf("strong_csv") }
    var step by remember { mutableIntStateOf(1) }
    var encryptedBackups by remember { mutableStateOf<List<File>>(emptyList()) }
    var selectedEncrypted by remember { mutableStateOf<File?>(null) }
    var selectedDocument by remember { mutableStateOf<String?>(null) }
    var readingDocument by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var decryptedPayload by remember { mutableStateOf<String?>(null) }
    var previewText by remember { mutableStateOf("") }
    var restoreStatus by remember { mutableStateOf("") }
    var isDecrypting by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    var legacyHintAvailable by remember { mutableStateOf(false) }
    val pickEncryptedDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            readingDocument = true
            selectedDocument = null
            selectedEncrypted = null
            decryptedPayload = null
            previewText = ""
            passphrase = ""
            restoreStatus = ""
            try {
                selectedDocument = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)) { "Document could not be opened." }
                        .use { readEncryptedBackupDocument(it) }
                }
                step = 2
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { restoreStatus = "Could not open encrypted snapshot: ${error.message}" }
            finally { readingDocument = false }
        }
    }
    LaunchedEffect(Unit) {
        legacyHintAvailable = !settingsRepository.getString("backup_passphrase_hint").isNullOrBlank()
        backupHealth = settingsRepository.getString("last_backup_health").orEmpty().ifBlank { "unknown" }
        val root = context.filesDir
        encryptedBackups = withContext(Dispatchers.IO) {
            root.listFiles().orEmpty()
                .filter { it.isFile && it.name.startsWith("ironlog_snapshot_encrypted_") && it.extension.equals("json", true) }
                .sortedByDescending { it.lastModified() }
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(c.bg).settingsToolInsets(),
        contentPadding = settingsPagePadding,
        verticalArrangement = com.ironlog.app.ui.theme.appCardSpacedBy(settingsPageSectionGap),
    ) {
        item { ScreenHeader(title = "Restore data", onBack = onBack) }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().appPadding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
                    Text("Encrypted Restore Wizard", color = c.text, fontSize = IronLogType.section.fontSize.sp)
                    Text("Step $step / 3", color = c.accent, fontSize = IronLogType.meta.fontSize.sp)
                    when (step) {
                        1 -> {
                            Text("Choose an encrypted snapshot from your device or cloud storage, or select a local copy below. Nothing is restored until you review and confirm.", color = c.subtext)
                            Button(enabled = !readingDocument, onClick = {
                                pickEncryptedDocument.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
                            }) { Text(if (readingDocument) "Reading document…" else "Choose encrypted snapshot file", textAlign = TextAlign.Center) }
                            if (encryptedBackups.isEmpty()) {
                                Text("No encrypted snapshots found.", color = c.muted)
                            } else {
                                encryptedBackups.forEach { file ->
                                    AssistChip(
                                        enabled = !readingDocument,
                                        onClick = {
                                            selectedEncrypted = file
                                            selectedDocument = null
                                            decryptedPayload = null
                                            previewText = ""
                                            restoreStatus = ""
                                            passphrase = ""
                                        },
                                        label = { Text(file.name, color = if (selectedEncrypted?.absolutePath == file.absolutePath) c.accent else c.text, textAlign = TextAlign.Center) },
                                    )
                                }
                            }
                            Button(enabled = selectedEncrypted != null && !readingDocument, onClick = { step = 2 }) { Text("Next: Decrypt", textAlign = TextAlign.Center) }
                        }
                        2 -> {
                            Text(selectedEncrypted?.name ?: "Selected encrypted document", color = c.subtext)
                            OutlinedTextField(
                                value = passphrase,
                                onValueChange = { passphrase = it },
                                label = { Text("Passphrase") },
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                enabled = !isDecrypting,
                                singleLine = true,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                enabled = !isDecrypting && passphrase.length >= 8,
                                onClick = {
                                    val file = selectedEncrypted
                                    val document = selectedDocument
                                    if ((file != null || document != null) && passphrase.length >= 8 && !isDecrypting) {
                                        val enteredPhrase = passphrase
                                        isDecrypting = true
                                        scope.launch {
                                            try {
                                                val raw = document ?: withContext(Dispatchers.IO) {
                                                    requireNotNull(file).inputStream().use { readEncryptedBackupDocument(it) }
                                                }
                                                val (payload, preview) = withContext(Dispatchers.Default) {
                                                    val payload = com.ironlog.app.data.repository.EncryptedBackupCodec.decrypt(raw, enteredPhrase)
                                                    val preview = importExportRepository.previewImportPayload(payload)
                                                    require(preview.valid) { preview.reason ?: "Invalid backup" }
                                                    payload to preview
                                                }
                                                decryptedPayload = payload
                                                previewText = "Preview: ${preview.workouts} workouts · ${preview.plans} plans · ${preview.sets} sets · ${preview.bodyMeasurements} measurements\n${preview.warnings.joinToString("\n")}"
                                                restoreStatus = ""
                                                passphrase = ""
                                                step = 3
                                            } catch (cancelled: CancellationException) { throw cancelled }
                                            catch (error: Exception) { restoreStatus = "Decrypt failed: ${error.message}" }
                                            finally { isDecrypting = false }
                                        }
                                    }
                                },
                            ) { Text(if (isDecrypting) "Decrypting…" else "Decrypt & Preview", textAlign = TextAlign.Center) }
                            if (selectedEncrypted != null && legacyHintAvailable && restoreStatus.startsWith("Decrypt failed")) {
                                Text("Older versions could encrypt with the saved masked hint by mistake. For an old local snapshot only, you can explicitly load that legacy value and try again. Re-export under a new passphrase after recovery.", color = c.subtext)
                                androidx.compose.material3.TextButton(enabled = !isDecrypting, onClick = {
                                    scope.launch { passphrase = settingsRepository.getString("backup_passphrase_hint").orEmpty() }
                                }) { Text("Use saved legacy hint for recovery", textAlign = TextAlign.Center) }
                            }
                        }
                        else -> {
                            Text(previewText, color = c.subtext)
                            Button(
                                onClick = { showRestore = true },
                                enabled = decryptedPayload != null,
                            ) { Text("Review Merge / Replace", textAlign = TextAlign.Center) }
                        }
                    }
                    if (step > 1) androidx.compose.material3.TextButton(enabled = !isDecrypting, onClick = {
                        step = 1
                        selectedEncrypted = null
                        selectedDocument = null
                        passphrase = ""
                        decryptedPayload = null
                        previewText = ""
                        restoreStatus = ""
                    }) { Text("Choose another snapshot", textAlign = TextAlign.Center) }
                    if (restoreStatus.isNotBlank()) {
                        Text(restoreStatus, color = c.accent, fontSize = IronLogType.meta.fontSize.sp)
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().appPadding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
                    Text("Restore from local backup or import normalized files.", color = c.subtext)
                    Text("Backup health: $backupHealth", color = c.accent, fontSize = IronLogType.meta.fontSize.sp)
                    Button(onClick = onOpenBackupCenter) { Text("Restore from Backup Center", textAlign = TextAlign.Center) }
                    Button(onClick = onOpenImportCenter) { Text("Open Import Center", textAlign = TextAlign.Center) }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = c.card), border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder)) {
                Column(Modifier.fillMaxWidth().appPadding(settingsCardPadding), verticalArrangement = appSpacedBy(8.dp)) {
                    Text("Direct Source Import", color = c.text, fontSize = IronLogType.section.fontSize.sp)
                    AssistChip(onClick = { selectedSource = "strong_csv" }, label = { Text("Strong CSV", color = if (selectedSource == "strong_csv") c.accent else c.text, textAlign = TextAlign.Center) })
                    AssistChip(onClick = { selectedSource = "hevy_csv" }, label = { Text("Hevy CSV", color = if (selectedSource == "hevy_csv") c.accent else c.text, textAlign = TextAlign.Center) })
                    AssistChip(onClick = { selectedSource = "openweight_json" }, label = { Text("OpenWeight JSON", color = if (selectedSource == "openweight_json") c.accent else c.text, textAlign = TextAlign.Center) })
                    AssistChip(onClick = { selectedSource = "ironlog_json" }, label = { Text("Ironlog Backup JSON", color = if (selectedSource == "ironlog_json") c.accent else c.text, textAlign = TextAlign.Center) })
                    Button(onClick = { onOpenDataPortability(selectedSource) }) { Text("Open Validated Import Preview", textAlign = TextAlign.Center) }
                }
            }
        }
    }
    if (showRestore && decryptedPayload != null) {
        BackupRestoreDialog(decryptedPayload!!, importExportRepository, onDismiss = { showRestore = false }) { result ->
            showRestore = false
            decryptedPayload = null
            selectedDocument = null
            selectedEncrypted = null
            passphrase = ""
            step = 1
            restoreStatus = "Restored ${result.workouts} workouts." + if (result.recoverySnapshot != null) " Recovery snapshot saved in Backup Center." else ""
            onRestoreComplete()
        }
    }
}
