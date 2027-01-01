package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.ui.components.map.CardioRouteMap
import com.ironlog.app.ui.context.ThemeProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/** Goes through the real map's layers button and persistence callbacks, not a substitute picker. */
class CardioMapLayersInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun chosenLayerAndRouteColourSurviveMapRemountAndThemeResetPersists() = runBlocking {
        val settings = SettingsRepository()
        val old = listOf("cardio_map_theme", "cardio_route_color").associateWith { settings.getString(it) }
        val generation = mutableIntStateOf(0)
        try {
            settings.setCardioMapTheme("AUTO")
            settings.setCardioRouteColor(null)
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                key(generation.intValue) { CardioRouteMap(emptyList(), dashboard = true) }
            } } }
            openLayers()
            // Exercise every persisted choice. Scroll to the actual radio control, including offscreen ones.
            for ((label, stored) in listOf("Light" to "LIGHT", "Dark" to "DARK", "Terrain" to "TERRAIN",
                "Satellite" to "SATELLITE", "Standard" to "AUTO", "Dark" to "DARK")) {
                compose.onNodeWithText(label, substring = false).performScrollTo().performClick()
                awaitSetting("cardio_map_theme", stored)
                awaitSelected(hasText(label))
            }
            compose.onNodeWithContentDescription("Colour #FC5200").performScrollTo().performClick()
            awaitSetting("cardio_route_color", "#FC5200")
            assertEquals("#FC5200", SettingsRepository().observeCardioRouteColor().first())
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithTag("map-layers-sheet").assertDoesNotExist()
            compose.runOnIdle { generation.intValue++ }
            openLayers()
            awaitSelected(hasText("Dark"))
            compose.onNodeWithContentDescription("Colour #FC5200").performScrollTo().assertIsSelected()
            compose.onNodeWithContentDescription("App theme colour").performScrollTo().performClick()
            awaitSetting("cardio_route_color", "THEME")
            assertNull(SettingsRepository().observeCardioRouteColor().first())
            awaitSelected(hasContentDescription("App theme colour"))
            androidx.test.espresso.Espresso.pressBack()
            compose.runOnIdle { generation.intValue++ }
            openLayers()
            compose.onNodeWithContentDescription("App theme colour").performScrollTo().assertIsSelected()
            assertEquals("DARK", SettingsRepository().observeCardioMapTheme().first())
        } finally {
            // Restore precisely the two owned preferences, including the original absence of a row.
            old.forEach { (name, value) ->
                if (value == null) settings.removeSetting(name) else settings.setString(name, value)
            }
        }
    }

    private fun awaitSelected(choice: SemanticsMatcher) {
        // A durable preference write precedes its asynchronous flow emission to Compose.
        compose.waitUntil(5000) { compose.onAllNodes(choice and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(choice).assertIsSelected()
    }

    private fun openLayers() {
        compose.onNodeWithContentDescription("Map layers").performClick()
        compose.onNodeWithTag("map-layers-sheet").assertIsDisplayed()
    }

    private fun awaitSetting(key: String, expected: String) {
        compose.waitUntil(10000) { runBlocking { SettingsRepository().getString(key) == expected } }
    }
}
