package com.ironlog.app.ui.screens.plans

import androidx.core.net.toUri
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ironlog.app.data.model.FullPlanObject
import com.ironlog.app.data.plan.PlanQrCodec
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Camera is opened only by the scan button; no scanned plan is imported without confirmation. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanQrScanScreen(onDismiss: () -> Unit, onImport: suspend (FullPlanObject) -> Unit) {
    val context = LocalContext.current
    val c = useTheme()
    val scope = rememberCoroutineScope()
    var payload by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val decoded = remember(payload) { payload?.let { runCatching { PlanQrCodec().decode(it) } } }
    val plan = decoded?.getOrNull()
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (contents == null) error = "Scan cancelled. You can try again or import a JSON file."
        else {
            // Bound before putting external data into saved instance state.
            payload = contents.takeIf { it.length <= PlanQrCodec.MAX_PAYLOAD_CHARS }
            error = if (payload == null) "This QR code exceeds the supported plan size. Use a JSON file." else null
        }
    }
    fun launchScanner() {
        error = null
        try {
            scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt("Scan an IronLog plan QR code").setBeepEnabled(false).setOrientationLocked(false))
        } catch (failure: Exception) {
            error = failure.message ?: "Camera unavailable. You can import the plan as JSON instead."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) launchScanner() else error = "Camera access is needed to scan. JSON file import remains available."
    }
    ModalBottomSheet(
        onDismissRequest = { if (!importing) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { !importing || it != SheetValue.Hidden }),
        containerColor = c.card,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 650.dp).navigationBarsPadding(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text("Import plan QR", color = c.text, style = MaterialTheme.typography.titleLarge) }
            item { Text("Scan offline, review the routine, then import a new copy. Existing plans and workout history stay intact.", color = c.muted) }
            item {
                Button(enabled = !importing, modifier = Modifier.fillMaxWidth(), onClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchScanner()
                    else permission.launch(Manifest.permission.CAMERA)
                }) { Text(if (payload == null) "Scan QR code" else "Scan another code") }
            }
            if (permissionDenied) item {
                TextButton(onClick = {
                    try { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
                    catch (failure: Exception) { error = "Could not open app settings." }
                }) { Text("Open camera permission settings") }
            }
            val visibleError = error ?: decoded?.exceptionOrNull()?.let { "Invalid IronLog plan: ${it.message.orEmpty()}" }
            if (visibleError != null) item { Text(visibleError, color = c.danger) }
            if (plan != null) {
                item {
                    Text(plan.name.orEmpty(), color = c.accent, style = MaterialTheme.typography.titleMedium)
                    Text("${plan.days.size} days · ${plan.days.sumOf { it.exercises.size }} exercises", color = c.muted)
                }
                itemsIndexed(plan.days) { index, day ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${index + 1}. ${day.name.orEmpty()}", color = c.text)
                        Text(day.exercises.joinToString(" · ") { "${it.name ?: it.exerciseId} (${it.sets} × ${it.reps})" }, color = c.muted)
                    }
                }
                item {
                    Button(enabled = !importing, modifier = Modifier.fillMaxWidth(), onClick = {
                        if (importing) return@Button
                        importing = true
                        error = null
                        scope.launch {
                            try { onImport(plan) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { error = failure.message ?: "Import failed. Your plans are unchanged." }
                            finally { importing = false }
                        }
                    }) { Text(if (importing) "Importing…" else "Import new copy") }
                }
            }
            item { TextButton(enabled = !importing, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") } }
        }
    }
}
