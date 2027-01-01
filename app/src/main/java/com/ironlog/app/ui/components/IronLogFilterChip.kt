package com.ironlog.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text

/**
 * Filter/selection chip with a deliberate selected state (CLAUDE-PHONE-007).
 *
 * The app maps Material secondaryContainer to the theme surface (IronLogApp.kt), so the stock FilterChip draws
 * its selected container in the surface colour and drops its border: the selected chip looked flatter than the
 * unselected ones. Here selection is shown three ways: a leading check (non-colour cue), an accent border and an
 * accent-tinted fill, with the label in the theme text colour. Semantics stay those of FilterChip (selected state).
 */
@Composable
fun IronLogFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = useTheme()
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier,
        enabled = enabled,
        leadingIcon = if (selected) {
            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            labelColor = c.text,
            selectedContainerColor = c.accent.copy(alpha = 0.24f),
            selectedLabelColor = c.text,
            selectedLeadingIconColor = c.accent,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = c.cardBorder,
            selectedBorderColor = c.accent,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.5.dp,
        ),
    )
}
