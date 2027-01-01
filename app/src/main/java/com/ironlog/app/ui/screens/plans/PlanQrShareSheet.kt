package com.ironlog.app.ui.screens.plans

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.ironlog.app.data.plan.renderPlanQr
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.UiPlan
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanQrShareSheet(plan: UiPlan, onDismiss: () -> Unit) {
    val c = useTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(plan) { mutableStateOf<Bitmap?>(null) }
    var error by remember(plan) { mutableStateOf<String?>(null) }
    var sharing by remember { mutableStateOf(false) }
    LaunchedEffect(plan) {
        try {
            bitmap = withContext(Dispatchers.Default) {
                val matrix = renderPlanQr(plan)
                val pixels = IntArray(matrix.width * matrix.height) { i ->
                    if (matrix[i % matrix.width, i / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }
                Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: "Could not create the QR code." }
    }
    ModalBottomSheet(
        onDismissRequest = { if (!sharing) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { !sharing || it != SheetValue.Hidden }),
        containerColor = c.card,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Share plan QR", color = c.text, style = MaterialTheme.typography.titleLarge)
            Text(plan.name, color = c.accent)
            Text("Includes plan notes and custom exercise definitions. No workout history or location.", color = c.muted)
            val image = bitmap
            if (image != null) {
                Image(image.asImageBitmap(), contentDescription = "QR code for ${plan.name}",
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f), filterQuality = FilterQuality.None)
            } else if (error == null) { CircularProgressIndicator(color = c.accent) }
            error?.let { Text(it, color = c.danger) }
            if (bitmap == null && error != null) Text("Use Share JSON in the plan menu for larger plans.", color = c.muted)
            Button(
                enabled = bitmap != null && !sharing,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val image = bitmap ?: return@Button
                    if (sharing) return@Button
                    sharing = true
                    scope.launch {
                        try {
                            val uri = withContext(Dispatchers.IO) {
                                val directory = File(context.cacheDir, "exports").apply { mkdirs() }
                                val file = File(directory, "ironlog-plan-${UUID.randomUUID()}.png")
                                file.outputStream().use { require(image.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Could not save QR image" } }
                                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                clipData = ClipData.newUri(context.contentResolver, "Plan QR", uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share ${plan.name}"))
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { error = failure.message ?: "Could not share the QR image." }
                        finally { sharing = false }
                    }
                },
            ) { Text(if (sharing) "Preparing…" else "Share QR image") }
            TextButton(enabled = !sharing, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}
