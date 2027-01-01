package com.ironlog.app.ui

import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.cardio.CardioActivityDetailScreen
import com.ironlog.app.ui.screens.cardio.CardioRecordingActions
import com.ironlog.app.ui.screens.cardio.CardioRecordingScreen
import com.ironlog.app.ui.screens.cardio.CardioMapDashboard
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

class CardioScreenSafetyInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun recordingActionsAreVisibleAndTappableAtDoubleFontInShortDashboard() {
        val status = mutableStateOf(CardioStatus.RECORDING)
        val commands = mutableListOf<CardioCommandType>()
        var backs = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ThemeProvider("dark") { MaterialTheme {
                    Box(Modifier.width(360.dp).height(300.dp)) {
                        CardioMapDashboard(
                            "Run", "12.34 km", "Time 58:23 · Pace 6:08 /km", "Recording · waiting for GPS",
                            onBack = { backs++ },
                            map = { _, _ -> Box(Modifier.fillMaxSize().testTag("fake-map")) },
                            actions = {
                                CardioRecordingActions(CardioSport.RUN, status.value, attached = true, fixReady = true,
                                    busy = false, hasStarted = true, floating = true, onAction = {
                                        commands += it
                                        if (it == CardioCommandType.PAUSE) status.value = CardioStatus.PAUSED
                                        if (it == CardioCommandType.RESUME) status.value = CardioStatus.RECORDING
                                    })
                            },
                            options = {},
                            statLines = listOf("Speed 9.8 km/h", "Elevation 300 m · Gain +42 m"),
                            safeDrawingInsets = WindowInsets(left = 16.dp, top = 24.dp, right = 20.dp, bottom = 28.dp),
                        )
                    }
                } }
            }
        }
        val map = compose.onNodeWithTag("fake-map").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertEquals(360f, (map.right - map.left).value, 1f)
        assertEquals(300f, (map.bottom - map.top).value, 1f)
        val top = compose.onNodeWithTag("dashboard-top-chrome").getUnclippedBoundsInRoot()
        val bottom = compose.onNodeWithTag("dashboard-bottom-chrome").getUnclippedBoundsInRoot()
        assertTrue(top.bottom <= bottom.top)
        compose.onNodeWithContentDescription("Pause").assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithContentDescription("Resume").assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithText("Finish & save").assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithContentDescription("Back").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(CardioCommandType.PAUSE, CardioCommandType.RESUME, CardioCommandType.FINISH), commands)
            assertEquals(1, backs)
        }
    }

    @Test fun staleDiscardNotificationOpensTheSavedActivityWithoutOfferingDiscard() = runBlocking {
        withSavedActivity { repository, uid ->
            val saved = AtomicReference<String>()
            val original = repository.activity(uid)
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                CardioRecordingScreen(CardioSport.RUN, uid, onBack = {}, onSaved = { saved.set(it) },
                    initiallyConfirmDiscard = true)
            } } }
            compose.waitUntil(15000) { saved.get() == uid }
            compose.onNodeWithText("Discard this activity?").assertDoesNotExist()
            assertEquals(original, repository.activity(uid))
        }
    }

    @Test fun detailBackProtectsDraftAndDiscardLeavesStoredMetadataUntouched() = runBlocking {
        withSavedActivity { repository, uid ->
            var backs = 0
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                CardioActivityDetailScreen(uid, onBack = { backs++ })
            } } }
            compose.waitUntil(30000) { compose.onAllNodesWithText("Edit details").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Title").assertDoesNotExist()
            compose.onNodeWithText("Edit details").performScrollTo().performClick()
            compose.onNodeWithText("Title").performTextReplacement("Unsaved title")
            compose.onNodeWithText("Close editor").performClick()
            compose.onNodeWithText("Discard unsaved details?").assertIsDisplayed()
            compose.onNodeWithText("Keep editing").performClick()
            compose.onNodeWithText("Title").performScrollTo().assertTextContains("Unsaved title")
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Discard unsaved details?").assertIsDisplayed()
            compose.onNodeWithText("Discard edits").performClick()
            compose.runOnIdle { assertEquals(1, backs) }
            assertEquals("Saved title", repository.activity(uid)!!.title)
        }
    }

    @Test fun savingDraftResetsBackGuardAndPersistsTrimmedDetails() = runBlocking {
        withSavedActivity { repository, uid ->
            var backs = 0
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                CardioActivityDetailScreen(uid, onBack = { backs++ })
            } } }
            compose.waitUntil(30000) { compose.onAllNodesWithText("Edit details").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Title").assertDoesNotExist()
            compose.onNodeWithText("Edit details").performScrollTo().performClick()
            compose.onNodeWithText("Title").performTextReplacement("  Updated title  ")
            compose.onNodeWithText("Notes").performScrollTo().performTextReplacement("  Updated notes  ")
            compose.onNodeWithText("Save details").performScrollTo().performClick()
            compose.waitUntil(30000) { compose.onAllNodesWithText("Details saved").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Back").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(1, backs) }
            compose.onNodeWithText("Discard unsaved details?").assertDoesNotExist()
            assertEquals("Updated title", repository.activity(uid)!!.title)
            assertEquals("Updated notes", repository.activity(uid)!!.notes)
        }
    }

    @Test fun savedDeleteRequiresConfirmationAndCancelKeepsActivity() = runBlocking {
        withSavedActivity { repository, uid ->
            compose.setContent { ThemeProvider("dark") { MaterialTheme { CardioActivityDetailScreen(uid, {}) } } }
            compose.waitUntil(30000) { compose.onAllNodesWithText("Delete activity").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Delete activity").performScrollTo().performClick()
            compose.onNodeWithText("Delete this activity?").assertIsDisplayed()
            compose.onNodeWithText("Cancel").performClick()
            org.junit.Assert.assertNotNull(repository.activity(uid))
        }
    }

    @Test fun failedMetadataSaveRetainsDraftInEditorForRetry() = runBlocking {
        withSavedActivity { repository, uid ->
            compose.setContent { ThemeProvider("dark") { MaterialTheme { CardioActivityDetailScreen(uid, {}) } } }
            compose.waitUntil(30000) { compose.onAllNodesWithText("Edit details").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Edit details").performScrollTo().performClick()
            compose.onNodeWithText("Title").performTextReplacement("Retry this title")
            repository.delete(uid) // Concurrent removal is a real persistence failure, not a fake UI error.
            compose.onNodeWithText("Save details").performScrollTo().performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("Save details").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Title").assertTextContains("Retry this title")
            compose.onNodeWithText("Save details").assertIsEnabled()
            compose.onNodeWithText("Close editor").performClick()
            compose.onNodeWithText("Discard unsaved details?").assertIsDisplayed()
        }
    }

    @Test fun indoorSavedSummaryHasNoEditableFieldsOrGpsControls(): Unit = runBlocking {
        val repository = CardioRepository()
        val uid = "indoor-ui-${UUID.randomUUID()}"
        repository.saveIndoorActivity(uid, CardioSport.ROWER, System.currentTimeMillis() - 1200000,
            600000, null, "Machine session", "Entered from console")
        try {
            compose.setContent { ThemeProvider("dark") { MaterialTheme { CardioActivityDetailScreen(uid, {}) } } }
            compose.waitUntil(30000) { compose.onAllNodesWithText("Edit details").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Title").assertDoesNotExist()
            compose.onNodeWithText("Notes").assertDoesNotExist()
            compose.onNodeWithContentDescription("Activity route map").assertDoesNotExist()
            compose.onNodeWithText("Export GPX").assertDoesNotExist()
            compose.onNodeWithText("Distance").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Not entered").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Edit details").performScrollTo().performClick()
            compose.onNodeWithText("Title").assertTextContains("Machine session")
        } finally { repository.delete(uid) }
    }

    private suspend fun withSavedActivity(block: suspend (CardioRepository, String) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".debug"))
        val repository = CardioRepository()
        val uid = "cardio-safety-${UUID.randomUUID()}"
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val monotonic = (SystemClock.elapsedRealtime() - 60000).coerceAtLeast(0)
        val wall = System.currentTimeMillis() - 60000
        fun clock(offset: Long) = CardioClock(wall + offset, monotonic + offset, boot)
        repository.prepare(CardioSport.RUN, clock(0), uid)
        try {
            repository.command(CardioCommand(uid, "start", CardioCommandType.START, clock(0)))
            repository.finalize(CardioCommand(uid, "finish", CardioCommandType.FINISH, clock(30000)))
            repository.updateMetadata(uid, "Saved title", "Saved notes")
            block(repository, uid)
        } finally { repository.delete(uid) }
    }
}
