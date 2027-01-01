package com.ironlog.app.ui.screens.cardio

import androidx.core.graphics.toColorInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import com.ironlog.app.ui.theme.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.ui.components.map.CardioMapLayer
import com.ironlog.app.ui.context.useTheme

/** Owner pick from the layers button; persisted, so every cardio map opens on the same layer. */
@Composable
internal fun rememberCardioMapLayer(): CardioMapLayer {
    val settings = remember { SettingsRepository() }
    val raw by remember { settings.observeCardioMapTheme() }.collectAsStateWithLifecycle("AUTO")
    return CardioMapLayer.entries.firstOrNull { it.name == raw } ?: CardioMapLayer.AUTO
}

/** True when the tiles under overlays are dark (forced Dark, Satellite, or Auto in a dark app theme). */
@Composable
internal fun rememberCardioMapDark(): Boolean = rememberCardioMapLayer().darkTiles(useTheme().bg.luminance() < .5f)

/** Route colour: the owner's pick, or the app theme accent by default. */
@Composable
internal fun rememberCardioRouteColor(): Color {
    val settings = remember { SettingsRepository() }
    val accent = useTheme().accent
    val stored by remember { settings.observeCardioRouteColor() }.collectAsStateWithLifecycle(null)
    return stored?.let { hexToColor(it) } ?: accent
}

/** Readable text colour on top of [background]; themes can have white or black accents. */
internal fun contrastOn(background: Color): Color {
    val ink = Color(0xFF111114)
    val luminance = background.luminance()
    val darkContrast = (luminance + .05f) / (ink.luminance() + .05f)
    val lightContrast = 1.05f / (luminance + .05f)
    return if (darkContrast >= lightContrast) ink else Color.White
}

internal fun colorToHex(color: Color): String = String.format("#%06X", color.toArgb() and 0xFFFFFF)
internal fun hexToColor(hex: String): Color? = runCatching { Color(hex.toColorInt()) }.getOrNull()

/** Swatches plus a full hue slider, so any colour is reachable. `null` selection means "app theme". */
@Composable
internal fun CardioColorPicker(selected: Color?, onSelect: (Color?) -> Unit, modifier: Modifier = Modifier, allowTheme: Boolean = true) {
    val c = useTheme()
    val swatches = listOf(Color.White, Color(0xFF111111), Color(0xFFFC5200), Color(0xFFFF2D55), Color(0xFFFFC107),
        Color(0xFFC6FF00), Color(0xFF00E5FF), Color(0xFF2979FF), Color(0xFFB388FF), Color(0xFFFF8FB1))
    var hue by remember { mutableFloatStateOf(selected?.let { hueOf(it) } ?: 20f) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (allowTheme) Box(Modifier.size(36.dp).clip(CircleShape).background(c.accent)
                .border(if (selected == null) 3.dp else 1.dp, if (selected == null) c.text else c.cardBorder, CircleShape)
                .clickable(role = Role.Button) { onSelect(null) }.testTag("color-theme")
                .semantics { contentDescription = "App theme colour"; this.selected = selected == null },
                contentAlignment = Alignment.Center) { Text("A", color = contrastOn(c.accent), fontSize = 13.sp) }
            swatches.forEach { swatch ->
                val on = selected != null && colorToHex(selected) == colorToHex(swatch)
                Box(Modifier.size(36.dp).clip(CircleShape).background(swatch)
                    .border(if (on) 3.dp else 1.dp, if (on) c.text else c.cardBorder, CircleShape)
                    .clickable(role = Role.Button) { onSelect(swatch) }
                    .semantics { contentDescription = "Colour ${colorToHex(swatch)}"; this.selected = on })
            }
        }
        // Any colour: a hue strip; saturation and brightness stay high so lines read on maps and photos.
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(12.dp).clip(CircleShape)
                .background(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, .9f, 1f) })))
            Slider(hue, { hue = it; onSelect(Color.hsv(it, .9f, 1f)) }, valueRange = 0f..359f,
                colors = SliderDefaults.colors(thumbColor = Color.hsv(hue, .9f, 1f), activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Custom colour hue" })
        }
    }
}

private fun hueOf(color: Color): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    return hsv[0]
}
