package com.ironlog.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.data.repository.WorkoutRepository
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.services.location.*
import com.ironlog.app.ui.context.LocalIronLogTheme
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.cardio.CardioRecordingActions
import com.ironlog.app.ui.screens.cardio.CardioRecordingScreen
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class CardioStartAndBackInstrumentedTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CardioEmulatorQaRule()).around(compose)

    @Test fun startIconHasReadableContrastAgainstWhiteAccent() = verifyStartContrast(Color.White)
    @Test fun startIconHasReadableContrastAgainstBlackAccent() = verifyStartContrast(Color.Black)
    @Test fun waitingGpsIconHasReadableContrastAgainstWhiteAccent() = verifyStartContrast(Color.White, false)
    @Test fun waitingGpsIconHasReadableContrastAgainstBlackAccent() = verifyStartContrast(Color.Black, false)

    private fun verifyStartContrast(accent: Color, ready: Boolean = true) {
        var command: CardioCommandType? = null
        compose.setContent { ThemeProvider("dark") {
            val colors = useTheme().copy(accent = accent)
            CompositionLocalProvider(LocalIronLogTheme provides colors) { MaterialTheme {
                CardioRecordingActions(CardioSport.RUN, CardioStatus.PREPARING, attached = true,
                    fixReady = ready, busy = false, hasStarted = false, floating = true, onAction = { command = it })
            } }
        } }
        compose.onNodeWithText("START", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("GPS", useUnmergedTree = true).assertDoesNotExist()
        val control = compose.onNodeWithContentDescription(if (ready) "Start run" else "Start run, waiting for GPS")
        val pixels = control.captureToImage().toPixelMap()
        val actualBackground = pixels[(pixels.width * .2f).toInt(), pixels.height / 2]
        // The filled play triangle covers its geometric centre; read the rendered glyph, not a theme guess.
        val actualInk = pixels[pixels.width / 2, pixels.height / 2]
        assertTrue("Actual control icon must meet 4.5:1 against its rendered disc",
            ColorUtils.calculateContrast(actualInk.toArgb(), actualBackground.toArgb()) >= 4.5)
        if (ready) {
            control.assertIsEnabled().performClick()
            compose.runOnIdle { assertEquals(CardioCommandType.START, command) }
        } else control.assertIsNotEnabled()
    }

    /** One physical Back only. A timeout is a regression, not permission to press Back again. */
    @Test fun oneBackDiscardsUnstartedRunLeavesScreenAndReleasesGpsSubscription() = verifyBack(delayPreparation = false)
    @Test fun oneBackCancelsPreparationBeforeTheSessionWriteReturns() = verifyBack(delayPreparation = true)

    private fun verifyBack(delayPreparation: Boolean) = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val repository = CardioRepository()
        assumeTrue("Preserve pre-existing QA cardio", repository.active() == null)
        assumeTrue("Preserve unfinished QA strength", WorkoutRepository().unfinishedStrengthSessions().isEmpty())
        val previousService = CardioRecordingService.state.value
        assumeTrue("Preserve an existing service owner", previousService.ownerUid == null ||
            previousService.status in setOf(CardioStatus.COMPLETED, CardioStatus.DISCARDED))
        grantLocation()
        val subscribers = AtomicInteger()
        val originalFactory = CardioRecordingService.sourceFactory
        val originalBeforePrepare = CardioRecordingService.beforePrepare
        val preparing = CompletableDeferred<Unit>()
        val allowPrepare = CompletableDeferred<Unit>()
        if (delayPreparation) CardioRecordingService.beforePrepare = {
            preparing.complete(Unit)
            allowPrepare.await()
        }
        val uid = "single-back-${UUID.randomUUID()}"
        val backs = AtomicInteger()
        val visible = mutableStateOf(true)
        CardioRecordingService.sourceFactory = { CardioLocationSource {
            flow {
                subscribers.incrementAndGet()
                try {
                    emit(CardioLocationEvent.Availability(true))
                    awaitCancellation() // Preparing only. No fabricated position or recorded sample.
                } finally { subscribers.decrementAndGet() }
            }
        } }
        try {
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                if (visible.value) CardioRecordingScreen(CardioSport.RUN, uid,
                    onBack = { backs.incrementAndGet(); visible.value = false },
                    onSaved = { error("An unstarted run must never be saved") })
                else Text("Left unstarted run")
            } } }
            if (delayPreparation) {
                withTimeout(15000) { preparing.await() }
                assertEquals(uid, CardioRecordingService.state.value.pendingOwnerUid)
                assertNotEquals(uid, CardioRecordingService.state.value.ownerUid)
                assertNull(repository.getSession(uid))
            } else compose.waitUntil(15000) {
                val state = CardioRecordingService.state.value
                state.ownerUid == uid && state.status == CardioStatus.PREPARING && subscribers.get() == 1
            }
            assertNull(repository.getSession(uid)?.startedAt)
            assertTrue(repository.points(uid).isEmpty())
            androidx.test.espresso.Espresso.pressBack()
            compose.waitUntil(5000) { backs.get() == 1 }
            compose.onNodeWithText("Left unstarted run").assertIsDisplayed()
            compose.onNodeWithTag("cardio-dashboard").assertDoesNotExist()
            allowPrepare.complete(Unit)
            withTimeout(5000) {
                while (subscribers.get() != 0 || repository.getSession(uid)?.status != CardioStatus.DISCARDED) delay(25)
            }
            assertEquals(1, backs.get())
            assertNotEquals(uid, repository.active()?.sessionUid)
            assertNull(repository.activity(uid))
        } finally {
            allowPrepare.complete(Unit)
            try {
                if (CardioRecordingService.state.value.pendingOwnerUid == uid) {
                    CardioRecordingService.cancelPreparation(context, uid)
                    withTimeout(5000) { while (CardioRecordingService.state.value.pendingOwnerUid == uid) delay(25) }
                }
                if (CardioRecordingService.state.value.ownerUid == uid &&
                    CardioRecordingService.state.value.status != CardioStatus.DISCARDED) {
                    CardioRecordingService.sendAction(context, uid, CardioCommandType.DISCARD)
                    withTimeout(5000) { while (subscribers.get() != 0) delay(25) }
                }
                repository.delete(uid)
            } finally {
                CardioRecordingService.beforePrepare = originalBeforePrepare
                CardioRecordingService.sourceFactory = originalFactory
            }
        }
    }

    @Test fun reconnectDetachedRecordingAndFinishWithTheOriginalPoints() = verifyDetached(CardioStatus.RECORDING, null)
    @Test fun reconnectDetachedAutoPausedRecordingAndFinishWithTheOriginalPoints() = verifyDetached(CardioStatus.AUTOPAUSED, CardioCommandType.AUTO_PAUSE)
    @Test fun reconnectDetachedPausedRecordingAndFinishWithTheOriginalPoints() = verifyDetached(CardioStatus.PAUSED, CardioCommandType.PAUSE)

    @Test fun discardFromNotificationWaitsForPendingReconnect() =
        verifyDetached(CardioStatus.RECORDING, null, discardDuringReconnect = true)

    private fun verifyDetached(detachedStatus: CardioStatus, pause: CardioCommandType?, discardDuringReconnect: Boolean = false) = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val repository = CardioRepository()
        assumeTrue("Preserve pre-existing QA cardio", repository.active() == null)
        assumeTrue("Preserve unfinished QA strength", WorkoutRepository().unfinishedStrengthSessions().isEmpty())
        val uid = "detached-" + UUID.randomUUID()
        grantLocation()
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val wall = System.currentTimeMillis() - 15000L
        val elapsed = SystemClock.elapsedRealtime() - 15000L
        fun clock(offset: Long) = CardioClock(wall + offset, elapsed + offset, boot)
        val saved = AtomicReference<String>()
        val backs = AtomicInteger()
        val showDiscard = mutableStateOf(false)
        val reconnecting = CompletableDeferred<Unit>()
        val allowReconnect = CompletableDeferred<Unit>()
        val originalBeforePrepare = CardioRecordingService.beforePrepare
        repository.prepare(CardioSport.RUN, clock(0), uid)
        try {
            if (discardDuringReconnect) CardioRecordingService.beforePrepare = {
                reconnecting.complete(Unit)
                allowReconnect.await()
            }
            repository.command(CardioCommand(uid, "start", CardioCommandType.START, clock(0)))
            repository.appendSamples(uid, listOf(0L, 5000L).map { offset ->
                CardioRouteSample(52.0, 21.0 + offset / 10000000.0, 5.0, wall + offset, elapsed + offset, boot)
            }, clock(5000))
            pause?.let { repository.command(CardioCommand(uid, "pause", it, clock(6000))) }
            val original = repository.points(uid)
            assertEquals(2, original.size)
            assertEquals(detachedStatus, repository.getSession(uid)?.status)
            assertNotEquals(uid, CardioRecordingService.state.value.ownerUid)
            compose.setContent { ThemeProvider("dark") { MaterialTheme {
                CardioRecordingScreen(CardioSport.RUN, uid, onBack = { backs.incrementAndGet() }, onSaved = { saved.set(it) },
                    initiallyConfirmDiscard = showDiscard.value)
            } } }
            compose.waitUntil(15000) { compose.onAllNodesWithText("Enable GPS / retry").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Enable GPS / retry").assertIsDisplayed().performClick()
            if (discardDuringReconnect) {
                withTimeout(15000) { reconnecting.await() }
                compose.runOnIdle { showDiscard.value = true }
                compose.onNodeWithText("Discard").assertIsDisplayed().assertIsNotEnabled()
                assertEquals(original, repository.points(uid))
                assertEquals(0, backs.get())
                allowReconnect.complete(Unit)
            }
            compose.waitUntil(15000) {
                CardioRecordingService.state.value.let { it.ownerUid == uid && it.status == CardioStatus.INTERRUPTED }
            }
            if (discardDuringReconnect) {
                compose.onNodeWithText("Discard").assertIsEnabled().performClick()
                compose.waitUntil(15000) { backs.get() == 1 }
                assertEquals(CardioStatus.DISCARDED, repository.getSession(uid)?.status)
                assertNull(repository.active())
                assertNull(saved.get())
            } else {
                compose.onNodeWithContentDescription("Resume").assertIsDisplayed().assertIsEnabled()
                compose.onNodeWithText("Finish & save").assertIsDisplayed().performClick()
                compose.waitUntil(15000) { saved.get() == uid }
                assertEquals(CardioStatus.COMPLETED, repository.getSession(uid)?.status)
                assertEquals(original, repository.points(uid))
                assertTrue(checkNotNull(repository.activity(uid)).metrics.distanceMeters > 0.0)
            }
        } finally {
            allowReconnect.complete(Unit)
            try {
                if (CardioRecordingService.state.value.let { it.pendingOwnerUid == uid || it.ownerUid == uid }) {
                    context.stopService(android.content.Intent(context, CardioRecordingService::class.java))
                    instrumentation.waitForIdleSync()
                }
                repository.delete(uid)
            } finally { CardioRecordingService.beforePrepare = originalBeforePrepare }
        }
    }

    private fun grantLocation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        for (permission in listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) {
            if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
                // Emulator QA package only, enforced by the outer rule before this method runs.
                android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    instrumentation.uiAutomation.executeShellCommand("pm grant ${context.packageName} $permission")
                ).use { it.readBytes() }
            }
        }
    }
}
