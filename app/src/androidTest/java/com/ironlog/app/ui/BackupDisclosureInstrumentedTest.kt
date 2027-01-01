package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsToggleable
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.services.AUTO_BACKUP_ERROR_KEY
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.settings.BackupCenterScreen
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/** Only renders the backup UI in the isolated QA package; never writes training fixtures. */
class BackupDisclosureInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun localBackupDisclosureAndExportActionRemainReachableAt150Percent() {
        render(1.5f)
        compose.onNodeWithContentDescription("Auto backup").performScrollTo()
            .assertIsDisplayed().assertIsToggleable()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText(DISCLOSURE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save Backup Schedule").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Create Encrypted Snapshot").performScrollTo().assertIsDisplayed()
    }

    @Test fun localBackupDisclosureRemainsReachableAtNormalFont() {
        render(1f)
        compose.onNodeWithText(DISCLOSURE).performScrollTo().assertIsDisplayed()
    }

    @Test fun storedErrorRendersSafeCopyAtLargeFont(): Unit = runBlocking {
        val repository = SettingsRepository()
        val old = repository.getString(AUTO_BACKUP_ERROR_KEY)
        try {
            repository.setString(AUTO_BACKUP_ERROR_KEY, "export_limit")
            render(1.5f)
            val message = "Auto backup could not finish because your data exceeds the supported backup size. Your existing copies are still available."
            compose.onNodeWithText(DISCLOSURE).performScrollTo().assertIsDisplayed()
            compose.waitUntil(10000) { compose.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(message).performScrollTo().assertIsDisplayed()
        } finally {
            if (old == null) repository.removeSetting(AUTO_BACKUP_ERROR_KEY)
            else repository.setString(AUTO_BACKUP_ERROR_KEY, old)
        }
    }

    private fun render(fontScale: Float) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                ThemeProvider("light") {
                    MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                        BackupCenterScreen()
                    }
                }
            }
        }
    }

    private companion object {
        const val DISCLOSURE = "Saved inside IronLog on this phone only. Uninstalling or losing the phone removes these copies. Save an encrypted snapshot to a file to keep one elsewhere."
    }
}
