package com.ironlog.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.components.InlineDisclosure
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogThemes
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.ThemeSelection
import com.ironlog.app.ui.theme.ThemeSurface
import com.ironlog.app.ui.theme.themeAccents

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceThemePicker(stored: String, onSelect: (String) -> Unit) {
    val c = useTheme()
    val selection = ThemeSelection.fromStored(stored)
    val surface = selection.effectiveSurface
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(
        onClick = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Theme", color = c.text, fontWeight = FontWeight.SemiBold)
            Text(selection.summary, color = c.subtext, fontSize = 12.sp)
        }
        Text(if (expanded) "Hide themes" else "Change theme", color = c.accent)
    }

    InlineDisclosure(expanded = expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Accent color", color = c.text, fontWeight = FontWeight.SemiBold)
            FlowRow(
                Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                themeAccents.forEach { accent ->
                    val value = ThemeSelection.encode(accent.id, surface)
                    val swatch = IronLogThemes.byName(value)
                    val selected = selection.accentId == accent.id
                    val shape = RoundedCornerShape(8.dp)
                    Column(
                        Modifier.width(66.dp).heightIn(min = 52.dp).clip(shape)
                            .border(1.dp, if (selected) c.accent else c.cardBorder, shape)
                            .selectable(selected, role = Role.RadioButton, onClick = { onSelect(value) })
                            .padding(horizontal = 3.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        Box(Modifier.size(21.dp).background(swatch.accent, CircleShape), contentAlignment = Alignment.Center) {
                            if (selected) Icon(Icons.Filled.Check, null, Modifier.size(15.dp), tint = swatch.textOnAccent)
                        }
                        Text(accent.label, color = c.text, fontSize = 10.sp, lineHeight = 13.sp, textAlign = TextAlign.Center)
                    }
                }
            }
            if (selection.accentId == "monet") {
                Text("Wallpaper follows Android 12+ colors. The swatch shows the fallback color.",
                    color = c.subtext, fontSize = 12.sp)
            }
            Text("Surface", color = c.text, fontWeight = FontWeight.SemiBold)
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ThemeSurface.entries.forEach { option ->
                    val selected = surface == option
                    val shape = RoundedCornerShape(100.dp)
                    Box(
                        Modifier.heightIn(min = 48.dp).clip(shape)
                            .background(if (selected) c.accentSoft else c.surface)
                            .border(1.dp, if (selected) c.accent else c.cardBorder, shape)
                            .selectable(selected, role = Role.RadioButton,
                                onClick = { onSelect(ThemeSelection.encode(selection.accentId, option)) })
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(option.label, color = c.text, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}
