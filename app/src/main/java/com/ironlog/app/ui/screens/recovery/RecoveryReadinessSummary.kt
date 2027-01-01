package com.ironlog.app.ui.screens.recovery

import com.ironlog.app.domain.intelligence.RecoveryReadinessPolicy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.domain.intelligence.RecoveryScore
import com.ironlog.app.ui.components.InlineDisclosure
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text

/** Presentation only; the supplied score and confidence retain their original evidence policy. */
@Composable
internal fun RecoveryReadinessSummary(
    score: RecoveryScore,
    confidence: String,
    painFlagged: Boolean,
    onCheckIn: () -> Unit,
) {
    val c = useTheme()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val color = when {
        painFlagged -> c.danger
        !score.hasEvidence -> c.muted
        score.score >= RecoveryReadinessPolicy.READY -> c.success
        score.score >= RecoveryReadinessPolicy.RECOVERING -> c.warning
        else -> c.danger
    }
    val directive = when {
        painFlagged -> "Review pain"
        !score.hasEvidence -> "Establish a baseline"
        score.score >= RecoveryReadinessPolicy.READY -> "Ready"
        score.score >= RecoveryReadinessPolicy.RECOVERING -> "Recovering"
        else -> "Reduce load"
    }
    Card(colors = CardDefaults.cardColors(containerColor = c.card), border = BorderStroke(1.dp, c.cardBorder)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Estimated readiness", color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(score.scoreOrNull?.toString() ?: "—", color = color, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(directive, color = color, fontWeight = FontWeight.SemiBold)
                    Text(confidence, color = c.subtext, fontSize = IronLogType.meta.fontSize.sp)
                }
            }
            // Pain information must never depend on opening a methodology disclosure.
            if (painFlagged) Text(score.explanation, color = c.danger, fontSize = IronLogType.meta.fontSize.sp)
            TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = 48.dp).semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }) {
                Text(if (expanded) "Hide readiness explanation" else "How readiness is estimated")
            }
            InlineDisclosure(expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(score.state.replaceFirstChar { it.titlecase() }, color = c.text)
                    if (!painFlagged) Text(score.explanation, color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
                }
            }
            OutlinedButton(onClick = onCheckIn, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = c.accent)) {
                Text("Update manual check-in")
            }
        }
    }
}
