package com.ironlog.app.ui.screens.settings

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.components.IronLogFilterChip
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appSpacedBy
import com.ironlog.app.widget.WidgetAppearance

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WidgetAppearanceOptions() {
    val context = LocalContext.current
    val colors = useTheme()
    var appearance by remember(context) { mutableStateOf(WidgetAppearance.read(context)) }
    Text("Home screen widgets", color = colors.text, fontSize = IronLogType.body.fontSize.sp)
    Text("Choose how your widgets show Forge Fox artwork", color = colors.subtext, fontSize = IronLogType.meta.fontSize.sp)
    FlowRow(horizontalArrangement = appSpacedBy(8.dp)) {
        WidgetAppearance.entries.forEach { option ->
            IronLogFilterChip(selected = appearance == option, label = option.label, onClick = {
                if (appearance != option) {
                    appearance = option
                    WidgetAppearance.save(context, option)
                }
            })
        }
    }
}
