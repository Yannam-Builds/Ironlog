package com.ironlog.app.ui.screens.recovery

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ironlog.app.domain.intelligence.ManualRecoveryInput
import com.ironlog.app.domain.intelligence.RecoveryReadinessEngine
import com.ironlog.app.domain.intelligence.RecoveryReadinessPolicy
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.body.ATLAS_VIEWBOX
import com.ironlog.app.ui.screens.body.BodyHalfCanvas
import com.ironlog.app.ui.screens.body.BodyPathPiece
import com.ironlog.app.ui.screens.body.atlasColor
import com.ironlog.app.ui.screens.body.buildDisplayReadiness
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text

/** Session display preference shared by Home and the expanded map. Never written to training data. */
internal class AtlasLayerState : ViewModel() {
    val heat = mutableStateOf(false)
}

@Composable
internal fun atlasHeatState(): androidx.compose.runtime.MutableState<Boolean> {
    val owner = LocalActivity.current as? ViewModelStoreOwner ?: LocalViewModelStoreOwner.current
    if (owner == null) return remember { mutableStateOf(false) }
    return viewModel<AtlasLayerState>(viewModelStoreOwner = owner).heat
}

private val LEGEND = listOf(
    "< 65%"   to "danger",
    "65–84%"  to "warning",
    "≥ 85%"   to "success",
    "No data" to "faint",
)

/**
 * Compact muscle-map card shown on the HomeScreen.
 * Mirrors the RN RecoveryHeatmap component.
 *
 * @param groupReadiness  Output of [RecoveryReadinessEngine.readinessByRegion] —
 *                        keyed by group name (Push, Pull, Legs, …).
 */
@Composable
fun RecoveryHeatmapCard(
    groupReadiness: Map<String, Double>,
    bodyReadiness: Map<String, Double> = emptyMap(),
    manualRecoveryInput: ManualRecoveryInput? = null,
    onTapExpand: () -> Unit,
    onOpenVolumeAnalytics: () -> Unit,
    painFlags: Set<String> = emptySet(),
    nowEpochMs: Long = System.currentTimeMillis(),
) {
    val c = useTheme()
    val context = LocalContext.current
    var heat by atlasHeatState()
    val bodyMapDataset = com.ironlog.app.ui.screens.body.rememberBodyMapDataset(context)
    val displayReadiness = if (heat) remember(bodyReadiness) { buildDisplayReadiness(bodyReadiness) } else emptyMap()
    val recoveryScore = remember(groupReadiness, manualRecoveryInput, nowEpochMs) {
        RecoveryReadinessEngine.score(groupReadiness, manualRecoveryInput, nowEpochMs)
    }

    val sharedAspect = ATLAS_VIEWBOX.width / ATLAS_VIEWBOX.height
    val cardMapHeight = 280.dp

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = c.card),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.cardBorder),
        shape  = RoundedCornerShape(14.dp),
    ) {
        // ── Tappable body (header + maps + legend) ────────────────────────────
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onTapExpand)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            // Header row
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment     = Alignment.CenterVertically,
            ) {
                Text(
                    "Muscle recovery",
                    color       = c.muted,
                    fontSize = IronLogType.micro.fontSize.sp,
                    fontWeight  = FontWeight.Bold,
                    letterSpacing = 0.sp,
                )
                Text(
                    "Expand  ↗",
                    color     = c.muted,
                    fontSize = IronLogType.micro.fontSize.sp,
                    letterSpacing = 0.5.sp,
                )
            }

            Spacer(Modifier.height(10.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    recoveryScore.scoreOrNull?.toString() ?: "—",
                    color = when {
                        !recoveryScore.hasEvidence -> c.muted
                        recoveryScore.score >= RecoveryReadinessPolicy.READY -> c.success
                        recoveryScore.score >= RecoveryReadinessPolicy.RECOVERING -> c.warning
                        else -> c.danger
                    },
                    fontSize = IronLogType.display.fontSize.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (painFlags.isNotEmpty()) "Pain flagged · review recovery" else recoveryScore.state.replaceFirstChar { it.titlecase() },
                    color = c.muted,
                    fontSize = IronLogType.meta.fontSize.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(8.dp))

            // Keep each label centred on its figure. Cap the space between figures on wide screens.
            Row(
                modifier = Modifier.widthIn(max = cardMapHeight * 1.06f).align(Alignment.CenterHorizontally),
                verticalAlignment     = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Front
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Front", color = c.muted, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
                    Spacer(Modifier.height(2.dp))
                    BodyMapFixedSlot(
                        pieces = bodyMapDataset?.front?.pieces.orEmpty(),
                        readiness = displayReadiness,
                        painFlags = painFlags,
                        heat = heat,
                        aspect = sharedAspect,
                        modifier = Modifier.fillMaxWidth().height(cardMapHeight),
                    )
                }
                // Back
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Back", color = c.muted, fontSize = IronLogType.micro.fontSize.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
                    Spacer(Modifier.height(2.dp))
                    BodyMapFixedSlot(
                        pieces = bodyMapDataset?.back?.pieces.orEmpty(),
                        readiness = displayReadiness,
                        painFlags = painFlags,
                        heat = heat,
                        aspect = sharedAspect,
                        modifier = Modifier.fillMaxWidth().height(cardMapHeight),
                    )
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            AtlasLayerControl(heat) { heat = it }
            if (heat) {
                Spacer(Modifier.height(8.dp))
                RecoveryLegendFlow()
            }
        }

        // ── Analytics button — styled like RN (accent border + tinted bg) ─────
        HorizontalDivider(color = c.cardBorder)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.accent.copy(alpha = 0.10f))
                .clickable(onClick = onOpenVolumeAnalytics)
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Open volume analytics",
                color         = c.accent,
                fontSize = IronLogType.eyebrow.fontSize.sp,
                fontWeight    = FontWeight.ExtraBold,
                letterSpacing = 0.sp,
            )
        }
    }
}

@Composable
private fun BodyMapFixedSlot(
    pieces: List<BodyPathPiece>,
    readiness: Map<String, Double>,
    aspect: Float,
    heat: Boolean,
    modifier: Modifier = Modifier,
    painFlags: Set<String> = emptySet(),
) {
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        BodyHalfCanvas(
            pieces = pieces,
            heat = heat,
            viewBox = ATLAS_VIEWBOX,
            readiness = readiness,
            painFlags = painFlags,
            modifier = Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = true),
            verticalAnchor = com.ironlog.app.ui.screens.body.VerticalAnchor.CENTER,
            cacheRaster = !heat && painFlags.isEmpty(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecoveryLegendFlow() {
    val c = useTheme()
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LEGEND.forEach { (label, key) ->
            val dotColor = when (key) {
                "danger" -> c.danger
                "warning" -> c.warning
                "success" -> c.success
                else -> c.atlasColor(null, false, true)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(
                    label,
                    color = c.subtext,
                    fontSize = IronLogType.meta.fontSize.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** The ink layer is an illustration. The threshold legend belongs only to the recovery layer. */
@Composable
internal fun AtlasLayerControl(heat: Boolean, change: (Boolean) -> Unit) {
    val c = useTheme()
    Row(Modifier.selectableGroup().clip(CircleShape).background(c.surface),
        verticalAlignment = Alignment.CenterVertically) {
        for (mode in listOf(false, true)) {
            val active = mode == heat
            Box(Modifier.clip(CircleShape).heightIn(min = 48.dp)
                .selectable(active, role = Role.Tab) { change(mode) }
                .padding(3.dp).clip(CircleShape).background(if (active) c.accentSoft else c.surface)
                .padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                Text(if (mode) "Recovery" else "Anatomy", color = if (active) c.accent else c.subtext,
                    fontWeight = FontWeight.SemiBold, fontSize = IronLogType.meta.fontSize.sp)
            }
        }
    }
}
