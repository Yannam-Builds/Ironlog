package com.ironlog.app.ui.screens.workout

import androidx.core.graphics.toColorInt
import androidx.compose.runtime.mutableIntStateOf
import com.ironlog.app.ui.theme.appGapDp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import com.ironlog.app.ui.theme.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.domain.intelligence.CloudAiEngine
import com.ironlog.app.services.ShareService
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogRadius
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.util.formatDurationShort
import com.ironlog.app.util.formatWeightFromKg
import com.ironlog.app.util.calculatePlates
import com.ironlog.app.ui.screens.settings.GymProfileDto
import com.ironlog.app.ui.screens.settings.DEFAULT_PLATES
import com.ironlog.app.ui.screens.settings.PlateDto
import kotlin.time.Duration.Companion.milliseconds
import io.github.vinceglb.confettikit.compose.ConfettiKit
import io.github.vinceglb.confettikit.core.Party
import io.github.vinceglb.confettikit.core.Position
import io.github.vinceglb.confettikit.core.Rotation
import io.github.vinceglb.confettikit.core.emitter.Emitter
import io.github.vinceglb.confettikit.core.models.Shape
import io.github.vinceglb.confettikit.core.models.Size

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutCompletionSheet(
    totalSets: Int,
    totalVolume: Double,
    durationSeconds: Int,
    weightUnit: String,
    exerciseNames: List<String> = emptyList(),
    planDayName: String = "Free Session",
    goalMode: String = "hypertrophy",
    intelligenceMode: String = "training_intelligence",
    cloudBaseUrl: String = "",
    cloudApiKey: String = "",
    cloudModelName: String = "",
    cloudApiFormat: String = "openai",
    onComplete: (rating: Int, notes: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = useTheme()
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedRating by remember { mutableIntStateOf(0) }
    var workoutNotes by remember { mutableStateOf("") }
    val cloudConfigured = cloudApiKey.isNotBlank() && cloudBaseUrl.isNotBlank() && cloudModelName.isNotBlank()

    val comparison = plateVolumeComparison(totalVolume, weightUnit)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.card,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = appSpacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ── Trophy icon in accent circle ────────────────────────────────
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(72.dp)
                        .background(c.accent.copy(alpha = 0.14f), CircleShape)
                        .border(1.dp, c.accent.copy(alpha = 0.35f), CircleShape),
                )
                Icon(
                    Icons.Outlined.EmojiEvents,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(36.dp),
                )
            }

            // ── Eyebrow + title ─────────────────────────────────────────────
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = appSpacedBy(4.dp)) {
                Text(
                    "Session complete",
                    color = c.accent,
                    fontSize = IronLogType.eyebrow.fontSize.sp,
                    fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
                    letterSpacing = IronLogType.eyebrow.letterSpacing.sp,
                )
                Text(
                    "Great work. Keep it up.",
                    color = c.text,
                    fontWeight = FontWeight(IronLogType.title.fontWeight),
                    fontSize = IronLogType.title.fontSize.sp,
                )
            }

            // ── Stats row ───────────────────────────────────────────────────
            FlowRow(
                Modifier
                    .fillMaxWidth()
                    .background(c.surface, RoundedCornerShape(IronLogRadius.lg.dp))
                    .border(1.dp, c.cardBorder, RoundedCornerShape(IronLogRadius.lg.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CompletionStat("Duration", formatDurationShort(durationSeconds))
                CompletionStat(if (totalSets == 1) "Set" else "Sets", totalSets.toString())
                CompletionStat("Volume", formatWeightFromKg(totalVolume, weightUnit))
            }

            if (comparison != null) {
                Text(
                    comparison,
                    color = c.subtext,
                    fontSize = IronLogType.meta.fontSize.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            // ── AI Session Debrief ──────────────────────────────────────────
            WorkoutCloudDebrief(
                intelligenceMode = intelligenceMode,
                configured = cloudConfigured,
                requestKey = listOf(cloudBaseUrl, cloudApiKey, cloudModelName, cloudApiFormat,
                    planDayName, exerciseNames, goalMode),
                load = {
                    CloudAiEngine.askDayEvaluation(cloudBaseUrl, cloudApiKey, cloudModelName,
                        cloudApiFormat, planDayName, exerciseNames, goalMode)
                },
            )

            // ── Star rating ─────────────────────────────────────────────────
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = appSpacedBy(8.dp),
            ) {
                Text(
                    "Rate this session",
                    color = c.muted,
                    fontSize = IronLogType.eyebrow.fontSize.sp,
                    fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
                    letterSpacing = IronLogType.eyebrow.letterSpacing.sp,
                )
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    (1..5).forEach { star ->
                        Box(
                            Modifier
                                .size(48.dp)
                                .semantics { contentDescription = "Workout rating $star out of 5" }
                                .selectable(selectedRating == star, role = Role.RadioButton) { selectedRating = star },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (star <= selectedRating) "★" else "☆",
                                color = if (star <= selectedRating) c.gold else c.subtext,
                                fontWeight = FontWeight(IronLogType.display.fontWeight),
                                fontSize = IronLogType.metric.fontSize.sp,
                            )
                        }
                    }
                }
            }

            // ── Workout notes ────────────────────────────────────────────────
            OutlinedTextField(
                value = workoutNotes,
                onValueChange = { workoutNotes = it },
                placeholder = { Text("Add session notes (optional)…", color = c.muted, fontSize = IronLogType.body.fontSize.sp) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
            )

            // ── Primary CTA ─────────────────────────────────────────────────
            Button(
                onClick = { onComplete(selectedRating, workoutNotes.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(IronLogRadius.lg.dp),
            ) {
                Text(
                    "Save & finish",
                    color = c.textOnAccent,
                    fontWeight = FontWeight(IronLogType.button.fontWeight),
                    fontSize = IronLogType.section.fontSize.sp,
                    letterSpacing = IronLogType.button.letterSpacing.sp,
                )
            }

            // ── Share link ──────────────────────────────────────────────────
            Text(
                "Share summary",
                color = c.accent,
                fontWeight = FontWeight(IronLogType.button.fontWeight),
                fontSize = IronLogType.meta.fontSize.sp,
                letterSpacing = IronLogType.eyebrow.letterSpacing.sp,
                modifier = Modifier.clickable {
                    ShareService.shareMinimalCardImage(
                        context = context,
                        title = "Ironlog Workout",
                        headline = "Session Complete",
                        metrics = listOf(
                            ShareService.ShareMetric("Duration", formatDurationShort(durationSeconds)),
                            ShareService.ShareMetric("Sets", totalSets.toString()),
                            ShareService.ShareMetric("Volume", formatWeightFromKg(totalVolume, weightUnit)),
                            ShareService.ShareMetric("Rating", if (selectedRating > 0) "$selectedRating/5" else "-"),
                        ),
                        footnote = comparison,
                    )
                },
            )
            Spacer(Modifier.height(appGapDp(12.dp)))
        }
    }
}

@Composable
private fun CompletionStat(label: String, value: String) {
    val c = useTheme()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = appSpacedBy(4.dp)) {
        Text(
            value,
            color = c.text,
            fontWeight = FontWeight(IronLogType.title.fontWeight),
            fontSize = IronLogType.title.fontSize.sp,
        )
        Text(
            label,
            color = c.muted,
            fontSize = IronLogType.meta.fontSize.sp,
            fontWeight = FontWeight(IronLogType.eyebrow.fontWeight),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CopyPreviousModal(
    ghostSets: List<com.ironlog.app.ui.state.GhostSet>,
    tracking: com.ironlog.app.domain.training.TrackingMode,
    weightUnit: String,
    onCopy: (com.ironlog.app.ui.state.GhostSet) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = useTheme()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.card) {
        Column(Modifier.appPadding(horizontal = 20.dp).appPadding(bottom = 24.dp), verticalArrangement = appSpacedBy(16.dp)) {
            Text(
                "Copy Previous",
                color = c.text,
                fontWeight = FontWeight(IronLogType.title.fontWeight),
                fontSize = IronLogType.title.fontSize.sp,
            )
            Text(
                "Tap a set to fill the inputs. Log it when you complete the set.",
                color = c.muted,
                fontSize = IronLogType.body.fontSize.sp,
            )
            ghostSets.forEachIndexed { idx, gs ->
                val performance = previousSetLabel(gs.weight, gs.reps, tracking, weightUnit)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(IronLogRadius.md.dp))
                        .background(c.surface)
                        .border(1.dp, c.faint, RoundedCornerShape(IronLogRadius.md.dp))
                        .clickable { onCopy(gs) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Set ${idx + 1}", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                    Text(performance, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = IronLogType.body.fontSize.sp)
                    Text("USE →", color = c.accent, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SupersetModal(
    selected: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = useTheme()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val options = listOf("" to "No superset", "A" to "Group A", "B" to "Group B", "C" to "Group C")
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.card) {
        Column(Modifier.appPadding(20.dp), verticalArrangement = appSpacedBy(12.dp)) {
            Text("Superset", color = c.text, fontWeight = FontWeight.Bold, fontSize = IronLogType.title.fontSize.sp)
            options.forEach { (value, label) ->
                val isActive = (selected ?: "") == value
                val color = when (value) {
                    "A" -> Color(0xFFFF7043)
                    "B" -> Color(0xFF42A5F5)
                    "C" -> Color(0xFF66BB6A)
                    else -> c.muted
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(IronLogRadius.md.dp))
                        .background(if (isActive) color.copy(alpha = 0.18f) else c.surface)
                        .border(1.dp, if (isActive) color else c.cardBorder, RoundedCornerShape(IronLogRadius.md.dp))
                        .clickable { onSelect(value.ifBlank { null }) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, color = if (isActive) color else c.text, fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal)
                    if (isActive) Text("✓", color = color, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(appGapDp(12.dp)))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlateModal(
    targetKg: Double,
    activeProfile: GymProfileDto?,
    settingsBarWeightKg: Double,
    weightUnit: String,
    onClose: () -> Unit
) {
    val c = useTheme()
    val barWeight = activeProfile?.barWeightKg ?: settingsBarWeightKg
    val inventory = activeProfile?.plates ?: DEFAULT_PLATES
    val result = remember(targetKg, barWeight, inventory) { calculatePlates(targetKg, barWeight, inventory) }

    ModalBottomSheet(
        onDismissRequest = onClose,
        containerColor = c.bg,
        dragHandle = null
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = appSpacedBy(16.dp),
        ) {
            // FIXED: 1
            Text("Plate calculator", color = c.muted, fontSize = IronLogType.eyebrow.fontSize.sp, letterSpacing = IronLogType.eyebrow.letterSpacing.sp)
            Text(
                "Load ${formatWeightFromKg(targetKg, weightUnit)}",
                color = c.text,
                fontSize = IronLogType.title.fontSize.sp,
                fontWeight = FontWeight.SemiBold
            )

            if (!result.isValid) {
                Text(
                    if (targetKg < barWeight) "The bar alone weighs ${formatWeightFromKg(barWeight, weightUnit)}, above the target."
                    else "Available plates reach ${formatWeightFromKg(result.achievedWeightKg, weightUnit)} · ${formatWeightFromKg(result.remainderKg, weightUnit)} short of the requested load.",
                    color = c.danger,
                    fontSize = IronLogType.body.fontSize.sp
                )
            }

            // GAP-11: Visual barbell diagram
            if (result.platesPerSide.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = c.card),
                    border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().appPadding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = appSpacedBy(4.dp)) {
                        Text("Barbell view", color = c.muted, fontSize = IronLogType.micro.fontSize.sp, letterSpacing = 0.sp)
                        BarbellDiagram(
                            platesPerSide = result.platesPerSide,   // List<PlateDto>
                            inventory = inventory,
                            modifier = Modifier.fillMaxWidth().height(80.dp),
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = c.card),
                border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth().appPadding(16.dp), verticalArrangement = appSpacedBy(12.dp)) {
                    Text("BAR (${formatWeightFromKg(barWeight, weightUnit)})", color = c.muted, fontSize = IronLogType.eyebrow.fontSize.sp, letterSpacing = IronLogType.eyebrow.letterSpacing.sp)

                    if (result.platesPerSide.isEmpty()) {
                        Text("Bar only", color = c.text, fontSize = IronLogType.section.fontSize.sp, fontWeight = FontWeight.Bold)
                    } else {
                        result.platesPerSide.forEach { p ->
                            val assignedHex = inventory.firstOrNull { kotlin.math.abs(it.weightKg - p.weightKg) < 0.001 }?.color.orEmpty()
                            val plateColor = plateFillColor(p.weightKg, assignedHex)
                            Column(Modifier.fillMaxWidth().appPadding(vertical = 4.dp), verticalArrangement = appSpacedBy(6.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${formatWeightFromKg(p.weightKg, weightUnit)} plate",
                                        color = c.text,
                                        fontSize = IronLogType.section.fontSize.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text("x${p.quantity} per side", color = c.accent, fontSize = IronLogType.body.fontSize.sp, fontWeight = FontWeight.Bold)
                                }
                                Box(
                                    Modifier
                                        .width((8 + p.weightKg * 3).dp)
                                        .height(24.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(plateColor.copy(alpha = 0.85f))
                                        .border(1.dp, c.text.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                )
                                Text(
                                    "per side visual",
                                    color = c.muted,
                                    fontSize = IronLogType.micro.fontSize.sp,
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onClose,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent)
            ) {
                Text("Done", color = c.bg, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
            }
            Spacer(Modifier.height(appGapDp(40.dp)))
        }
    }
}

@Composable
internal fun ConfettiOverlay(
    modifier: Modifier = Modifier,
    burstId: Int,
    accent: Color,
) {
    val colors: List<Int> = remember(accent) {
        listOf(
            accent.toArgb(),
            Color(0xFFFFC857).toArgb(),
            Color(0xFF3DDC97).toArgb(),
            Color(0xFF64B5F6).toArgb(),
            Color(0xFFFF8A65).toArgb(),
            Color(0xFFE1BEE7).toArgb(),
            Color.White.toArgb(),
        )
    }
    val parties = remember(burstId, colors) {
        val sizes = listOf(
            Size(sizeInDp = 5, mass = 1.6f, massVariance = 0.35f),
            Size(sizeInDp = 7, mass = 2.3f, massVariance = 0.4f),
            Size(sizeInDp = 10, mass = 3.0f, massVariance = 0.45f),
        )
        val shapes = listOf(
            Shape.Circle,
            Shape.Square,
            Shape.Rectangle(0.48f),
        )
        val rotation = Rotation(
            enabled = true,
            speed = 9.5f,
            variance = 0.75f,
            multiplier2D = 1.0f,
            multiplier3D = 0.55f,
        )
        listOf(
            Party(
                speed = 12f,
                maxSpeed = 26f,
                damping = 0.88f,
                angle = 270,
                spread = 54,
                size = sizes,
                colors = colors,
                shapes = shapes,
                emitter = Emitter(duration = 260.milliseconds).max(90),
                position = Position.Relative(0.5, 0.72),
                timeToLive = 2600L,
                fadeOutEnabled = true,
                rotation = rotation,
            ),
            Party(
                speed = 13f,
                maxSpeed = 29f,
                damping = 0.87f,
                angle = 315,
                spread = 42,
                size = sizes,
                colors = colors,
                shapes = shapes,
                emitter = Emitter(duration = 220.milliseconds).max(55),
                position = Position.Relative(0.10, 0.84),
                timeToLive = 2500L,
                fadeOutEnabled = true,
                rotation = rotation,
            ),
            Party(
                speed = 13f,
                maxSpeed = 29f,
                damping = 0.87f,
                angle = 225,
                spread = 42,
                size = sizes,
                colors = colors,
                shapes = shapes,
                emitter = Emitter(duration = 220.milliseconds).max(55),
                position = Position.Relative(0.90, 0.84),
                timeToLive = 2500L,
                fadeOutEnabled = true,
                rotation = rotation,
            ),
        )
    }

    ConfettiKit(
        modifier = modifier,
        parties = parties,
    )
}

/** International-standard plate fill color, overridden by profile hex if set. */
private fun plateFillColor(weightKg: Double, hexOverride: String): Color {
    if (hexOverride.isNotBlank()) {
        runCatching { return Color(hexOverride.toColorInt()) }
    }
    return when {
        weightKg >= 25.0 -> Color(0xFFD32F2F)   // red
        weightKg >= 20.0 -> Color(0xFF1565C0)   // blue
        weightKg >= 15.0 -> Color(0xFFF9A825)   // yellow
        weightKg >= 10.0 -> Color(0xFF2E7D32)   // green
        weightKg >= 5.0  -> Color(0xFFF5F5F5)   // white / light
        weightKg >= 2.5  -> Color(0xFF8E44EC)   // violet: visible on every IronLog surface
        else             -> Color(0xFFBDBDBD)   // chrome
    }
}

/**
 * Canvas barbell diagram: bar + sleeve + plates stacked from center outward on both sides.
 * Heaviest plates are closest to the sleeve; lighter plates at the ends.
 * Plate height scales with weight so heavier plates are visually taller.
 */
@Composable
private fun BarbellDiagram(
    platesPerSide: List<PlateDto>,  // heaviest first (from calculatePlates / PlateCalculationResult)
    inventory: List<PlateDto>,
    modifier: Modifier = Modifier,
) {
    val c = useTheme()
    val barColor = c.subtext.copy(alpha = 0.7f)
    val sleeveColor = c.subtext

    // Flatten plate list: each PlateDto(wkg, qty) → qty individual plates
    val flatPlates: List<Pair<Double, Color>> = platesPerSide.flatMap { pd ->
        val hex = inventory.firstOrNull { kotlin.math.abs(it.weightKg - pd.weightKg) < 0.001 }?.color.orEmpty()
        val col = plateFillColor(pd.weightKg, hex)
        List(pd.quantity) { pd.weightKg to col }
    }

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val barH = 3.dp.toPx()
        val sleeveW = 28.dp.toPx()
        val sleeveH = 9.dp.toPx()
        val collarW = 4.dp.toPx()
        val collarH = 15.dp.toPx()
        val availablePerSide = (size.width / 2f - sleeveW / 2f - collarW - 6.dp.toPx()).coerceAtLeast(1f)
        val plateW = (availablePerSide / flatPlates.size.coerceAtLeast(1)).coerceIn(7.dp.toPx(), 13.dp.toPx())
        val outlineWidth = 1.dp.toPx()

        // Bar (full width)
        drawRect(barColor, topLeft = Offset(0f, cy - barH / 2f), size = androidx.compose.ui.geometry.Size(size.width, barH))

        // Sleeve (center, thicker)
        drawRect(sleeveColor, topLeft = Offset(cx - sleeveW / 2f, cy - sleeveH / 2f), size = androidx.compose.ui.geometry.Size(sleeveW, sleeveH))

        // Plates — right side (stack outward from sleeve)
        var rightX = cx + sleeveW / 2f + collarW
        flatPlates.forEach { (wkg, col) ->
            val pH = (size.height * (0.36f + (wkg / 25.0).toFloat() * 0.54f)).coerceIn(28.dp.toPx(), size.height * 0.92f)
            drawRect(col, topLeft = Offset(rightX, cy - pH / 2f), size = androidx.compose.ui.geometry.Size(plateW - outlineWidth, pH))
            drawRect(c.text.copy(alpha = 0.55f), topLeft = Offset(rightX, cy - pH / 2f), size = androidx.compose.ui.geometry.Size(plateW - outlineWidth, pH), style = Stroke(outlineWidth))
            rightX += plateW
        }

        // Plates — left side (mirror; heaviest still closest to sleeve)
        var leftX = cx - sleeveW / 2f - collarW
        flatPlates.forEach { (wkg, col) ->
            val pH = (size.height * (0.36f + (wkg / 25.0).toFloat() * 0.54f)).coerceIn(28.dp.toPx(), size.height * 0.92f)
            leftX -= plateW
            drawRect(col, topLeft = Offset(leftX + outlineWidth, cy - pH / 2f), size = androidx.compose.ui.geometry.Size(plateW - outlineWidth, pH))
            drawRect(c.text.copy(alpha = 0.55f), topLeft = Offset(leftX + outlineWidth, cy - pH / 2f), size = androidx.compose.ui.geometry.Size(plateW - outlineWidth, pH), style = Stroke(outlineWidth))
        }

        // Collars (drawn on top of plates so they're always visible)
        val collarColor = barColor.copy(alpha = 0.9f)
        drawRect(collarColor, topLeft = Offset(cx + sleeveW / 2f, cy - collarH / 2f), size = androidx.compose.ui.geometry.Size(collarW, collarH))
        drawRect(collarColor, topLeft = Offset(cx - sleeveW / 2f - collarW, cy - collarH / 2f), size = androidx.compose.ui.geometry.Size(collarW, collarH))
    }
}
