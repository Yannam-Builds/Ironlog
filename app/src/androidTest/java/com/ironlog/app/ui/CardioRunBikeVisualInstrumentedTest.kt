package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.Settings
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.services.location.*
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.screens.cardio.CardioRecordingScreen
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import java.io.File
import java.util.UUID

/** Actual recording UI and service with simulated stationary fixes. Never targets a physical phone. */
class CardioRunBikeVisualInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun actualRunAndBikeOverviewSettingsAndStartRenderWithoutStartingAnActivity() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = CardioRepository()
        assumeTrue("Preserve existing QA recording", repository.active() == null)
        val settings = SettingsRepository()
        val originalTheme = settings.getString("cardio_map_theme")
        val originalFactory = CardioRecordingService.sourceFactory
        val ids = listOf("visual-run-${UUID.randomUUID()}", "visual-bike-${UUID.randomUUID()}")
        val selection = mutableStateOf<Pair<CardioSport, String>?>(CardioSport.RUN to ids[0])
        CardioRecordingService.sourceFactory = { CardioLocationSource {
            flow {
                emit(CardioLocationEvent.Availability(true))
                while (true) {
                    val fix = CardioRouteSample(52.2297, 21.0122, 5.0, System.currentTimeMillis(),
                        SystemClock.elapsedRealtime(), Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0),
                        speedMetersPerSecond = 0.0, bearingDegrees = 90.0)
                    emit(CardioLocationEvent.Samples(listOf(fix)))
                    delay(1000)
                }
            }
        } }
        try {
            settings.setCardioMapTheme("TERRAIN")
            compose.setContent { ThemeProvider("dark") {
                MaterialTheme(colorScheme = useTheme().toMaterialColorScheme()) {
                    selection.value?.let { (sport, uid) ->
                        CardioRecordingScreen(sport, uid, onBack = { selection.value = null },
                            onSaved = { error("Visual inspection must not save an activity") })
                    } ?: Text("Visual inspection finished")
                }
            } }
            for ((index, sport) in listOf(CardioSport.RUN, CardioSport.BIKE).withIndex()) {
                if (index > 0) compose.runOnIdle { selection.value = sport to ids[index] }
                compose.waitUntil(20000) {
                    CardioRecordingService.state.value.ownerUid == ids[index] && CardioRecordingService.state.value.fixReady
                }
                compose.onNodeWithContentDescription("Start ${sport.displayName.lowercase()}").assertIsEnabled()
                screenshot("map27-${sport.name.lowercase()}-map.png")
                compose.onNodeWithText("Details", substring = false).performClick()
                compose.onNodeWithText("Overview", substring = false).assertIsSelected()
                compose.onNodeWithText("Active time").assertIsDisplayed()
                screenshot("map27-${sport.name.lowercase()}-overview.png")
                compose.onNodeWithText("Settings", substring = false).performClick()
                compose.onNodeWithText("Distance units").assertIsDisplayed()
                compose.onNodeWithContentDescription("Offline voice coach").assertIsToggleable().assertIsDisplayed()
                screenshot("map27-${sport.name.lowercase()}-settings.png")
                compose.onNodeWithText("Close", substring = false).performClick()
                androidx.test.espresso.Espresso.pressBack()
                compose.waitUntil(10000) { selection.value == null }
                assertNull(repository.activity(ids[index]))
                assertTrue(repository.points(ids[index]).isEmpty())
                repository.delete(ids[index])
            }
        } finally {
            try {
                val owner = CardioRecordingService.state.value.ownerUid
                if (owner in ids && CardioRecordingService.state.value.status != CardioStatus.DISCARDED) {
                    CardioRecordingService.sendAction(context, requireNotNull(owner), CardioCommandType.DISCARD)
                    withTimeout(5000) { while (CardioRecordingService.state.value.status != CardioStatus.DISCARDED) delay(25) }
                }
                ids.forEach { repository.delete(it) }
                if (originalTheme == null) settings.removeSetting("cardio_map_theme") else settings.setString("cardio_map_theme", originalTheme)
            } finally { CardioRecordingService.sourceFactory = originalFactory }
        }
    }

    private fun screenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try { File(instrumentation.targetContext.getExternalFilesDir(null), name).outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        } } finally { bitmap.recycle() }
    }
}
