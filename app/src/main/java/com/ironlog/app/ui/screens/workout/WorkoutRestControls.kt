package com.ironlog.app.ui.screens.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appSpacedBy

/** Measured by ActiveWorkoutViewport; never overlays the input list or changes timer ownership. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkoutRestControls(
    timeLabel: String, paused: Boolean, enabled: Boolean, contextLabel: String?,
    onAdd: () -> Unit, onToggle: () -> Unit, onSkip: () -> Unit, modifier: Modifier = Modifier,
) {
    val c = useTheme()
    Surface(modifier.fillMaxWidth(), color = c.card, contentColor = c.text,
        shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, c.cardBorder)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = appSpacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (paused) "REST PAUSED" else "REST", color = c.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(timeLabel, color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            contextLabel?.takeIf(String::isNotBlank)?.let {
                Text(it, color = c.subtext, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = enabled, onClick = onAdd,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "Add 30 seconds" }) { Text("+30s", color = if (enabled) c.text else c.muted) }
                TextButton(enabled = enabled, onClick = onToggle,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = if (paused) "Resume rest" else "Pause rest" }) {
                    Text(if (paused) "RESUME" else "PAUSE", color = if (enabled) c.text else c.muted)
                }
                TextButton(enabled = enabled, onClick = onSkip,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "Skip rest" }) { Text("Skip", color = if (enabled) c.accent else c.muted) }
            }
        }
    }
}
