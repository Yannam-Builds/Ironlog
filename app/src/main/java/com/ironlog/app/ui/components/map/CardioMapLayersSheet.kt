package com.ironlog.app.ui.components.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.screens.cardio.CardioColorPicker
import com.ironlog.app.ui.screens.cardio.colorToHex
import com.ironlog.app.ui.screens.cardio.hexToColor

/** Layer + route colour picker opened from the map's layers button (Strava reference layout). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardioMapLayersSheet(
    current: CardioMapLayer,
    routeHex: String?,
    onLayer: (CardioMapLayer) -> Unit,
    onRouteColor: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = useTheme()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.card, modifier = Modifier.testTag("map-layers-sheet")) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Map layers", style = MaterialTheme.typography.titleLarge, color = c.text)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CardioMapLayer.entries.forEach { option ->
                    val on = option == current
                    Column(Modifier.width(84.dp).selectable(on, role = Role.RadioButton) { onLayer(option) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(76.dp).clip(RoundedCornerShape(16.dp)).background(preview(option))
                            .border(if (on) 3.dp else 1.dp, if (on) c.accent else c.cardBorder, RoundedCornerShape(16.dp)))
                        Text(option.label, color = if (on) c.accent else c.text, style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Text(when (current) {
                CardioMapLayer.AUTO -> "Follows the app's light or dark theme."
                CardioMapLayer.TERRAIN -> "Shaded relief from Mapterhorn elevation data, light or dark with the app theme. Live 3D terrain is in Replay."
                CardioMapLayer.SATELLITE -> "Esri World Imagery. Tiles for the visible area are requested from Esri."
                else -> "Always ${current.label.lowercase()}, whatever the app theme."
            }, color = c.subtext, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(color = c.cardBorder)
            Text("Route colour", style = MaterialTheme.typography.titleMedium, color = c.text)
            CardioColorPicker(selected = routeHex?.let(::hexToColor), onSelect = { onRouteColor(it?.let(::colorToHex)) })
            Text(if (routeHex == null) "Matches the app theme accent." else "Custom colour $routeHex.",
                color = c.subtext, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun preview(layer: CardioMapLayer): Brush = when (layer) {
    CardioMapLayer.AUTO -> Brush.linearGradient(listOf(Color(0xFFF1EEE6), Color(0xFF2A2F37)))
    CardioMapLayer.LIGHT -> Brush.linearGradient(listOf(Color(0xFFF4F1EA), Color(0xFFE2DED3)))
    CardioMapLayer.DARK -> Brush.linearGradient(listOf(Color(0xFF1C2230), Color(0xFF0E1218)))
    CardioMapLayer.TERRAIN -> Brush.linearGradient(listOf(Color(0xFFE9E3D2), Color(0xFF9C8C6A), Color(0xFF5E6B4A)))
    CardioMapLayer.SATELLITE -> Brush.linearGradient(listOf(Color(0xFF3E5A35), Color(0xFF1F2E22), Color(0xFF6B6550)))
}
