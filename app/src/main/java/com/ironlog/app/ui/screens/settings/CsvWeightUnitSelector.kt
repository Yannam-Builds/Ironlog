package com.ironlog.app.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.useTheme
import androidx.compose.ui.text.style.TextAlign
import com.ironlog.app.ui.theme.Text

@Composable
internal fun CsvWeightUnitSelector(unit: String, enabled: Boolean, onSelect: (String) -> Unit) {
    val colors = useTheme()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Unlabelled CSV weights", color = colors.text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("kg", "lbs").forEach { value ->
                FilterChip(selected = unit == value, enabled = enabled,
                    onClick = { if (value != unit) onSelect(value) },
                    label = { Text(value, textAlign = TextAlign.Center) }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        Text("Units in column headers take priority.", color = colors.muted)
    }
}
