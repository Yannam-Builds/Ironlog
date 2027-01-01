package com.ironlog.app.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy

internal val settingsPagePadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
internal val settingsPageSectionGap = 16.dp
internal val settingsCardPadding = 16.dp
internal val settingsOptionPadding = 8.dp

internal fun Modifier.settingsToolInsets() = statusBarsPadding().navigationBarsPadding().imePadding()

/** Separate neighboring options and keep a heading close to its own controls. */
@Composable
internal fun SettingsOptionGroup(
    modifier: Modifier = Modifier,
    separated: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().appPadding(top = if (separated) 16.dp else 0.dp),
        verticalArrangement = appSpacedBy(8.dp),
        content = content,
    )
}
