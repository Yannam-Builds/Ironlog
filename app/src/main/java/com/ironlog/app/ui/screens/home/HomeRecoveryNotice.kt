package com.ironlog.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.components.InlineDisclosure
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.Text

/** Pain/schedule messages stay complete; inferred estimates retain their full explanation. */
@Composable
internal fun HomeRecoveryNotice(headline: String?, explanation: String) {
    val c = useTheme()
    var expanded by rememberSaveable(headline, explanation) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(headline ?: explanation, color = c.subtext, fontSize = IronLogType.meta.fontSize.sp,
            fontWeight = if (headline != null) FontWeight.Medium else FontWeight.Normal)
        if (headline != null && headline != explanation) {
            TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }) {
                Text(if (expanded) "Hide recovery explanation" else "Why this suggestion?", color = c.accent)
            }
            InlineDisclosure(expanded) {
                Text(explanation, color = c.muted, fontSize = IronLogType.meta.fontSize.sp)
            }
        }
    }
}
