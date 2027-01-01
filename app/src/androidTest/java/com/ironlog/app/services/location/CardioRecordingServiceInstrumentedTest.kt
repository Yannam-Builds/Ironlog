package com.ironlog.app.services.location

import android.Manifest
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.MainActivity
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.domain.cardio.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Runs only against the separate QA package; it never resets any existing workout or settings. */
@RunWith(AndroidJUnit4::class)
class CardioRecordingServiceInstrumentedTest {
    @Test fun fakeFixPauseResumeAndStaleCommandsKeepOneDurableOwner() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".debug")) { "Service tests require the isolated QA application" }
        val repository = CardioRepository()
        assumeTrue("Existing QA cardio session must be preserved", repository.active() == null)
        for (permission in listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) {
            instrumentation.uiAutomation.executeShellCommand("pm grant ${context.packageName} $permission").close()
        }
        val source = FakeSource()
        val original = CardioRecordingService.sourceFactory
        val uid = "gps-instrumented-${UUID.randomUUID()}"
        CardioRecordingService.sourceFactory = { source }
        val activity = ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java))
        try {
            await { CardioRecordingService.prerequisites(context).appVisible }
            val prerequisites = CardioRecordingService.prerequisites(context)
            assumeTrue("Location services and Google Play Services required", prerequisites.locationEnabled && prerequisites.playServicesAvailable)
            assertEquals(CardioStartBlocker.NONE, CardioRecordingService.prepare(context, CardioSport.RUN, uid))
            await { CardioRecordingService.state.value.ownerUid == uid }
            assertEquals(CardioStatus.PREPARING, repository.getSession(uid)?.status)
            source.events.send(CardioLocationEvent.Samples(listOf(sample(context))))
            await { CardioRecordingService.state.value.fixReady }
            assertTrue(repository.points(uid).isEmpty())
            assertFalse(CardioRecordingService.sendAction(context, "stale-owner", CardioCommandType.DISCARD))
            assertTrue(CardioRecordingService.sendAction(context, uid, CardioCommandType.START))
            await { CardioRecordingService.state.value.status == CardioStatus.RECORDING }
            delay(30)
            source.events.send(CardioLocationEvent.Samples(listOf(sample(context))))
            awaitSuspend { repository.points(uid).size == 1 }
            if (!SettingsRepository().observeCardioVoiceEnabled().first()) {
                assertNull(CardioRecordingService.route.value)
                val route = withTimeout(10000) {
                    CardioRecordingService.route.filterNotNull().first { it.points.size == 1 }
                }
                assertEquals(uid, route.session?.sessionUid)
                await { CardioRecordingService.route.value == null }
            }
            assertTrue(CardioRecordingService.sendAction(context, uid, CardioCommandType.PAUSE))
            await { CardioRecordingService.state.value.status == CardioStatus.PAUSED && source.collectors.get() == 0 }
            assertTrue(CardioRecordingService.sendAction(context, uid, CardioCommandType.RESUME))
            await { CardioRecordingService.state.value.busy }
            assertEquals(CardioStatus.PAUSED, repository.getSession(uid)?.status)
            source.events.send(CardioLocationEvent.Samples(listOf(sample(context))))
            await { CardioRecordingService.state.value.status == CardioStatus.RECORDING }
            assertTrue(CardioRecordingService.sendAction(context, uid, CardioCommandType.FINISH))
            await { CardioRecordingService.state.value.savedUid == uid }
            assertEquals(CardioStatus.COMPLETED, repository.getSession(uid)?.status)
            assertFalse(CardioRecordingService.sendAction(context, uid, CardioCommandType.RESUME))
            await { source.collectors.get() == 0 }
        } finally {
            if (CardioRecordingService.state.value.ownerUid == uid) {
                CardioRecordingService.sendAction(context, uid, CardioCommandType.DISCARD)
                context.stopService(Intent(context, CardioRecordingService::class.java))
                instrumentation.waitForIdleSync()
            }
            repository.delete(uid)
            activity.close()
            CardioRecordingService.sourceFactory = original
        }
    }
    private class FakeSource : CardioLocationSource {
        val events = Channel<CardioLocationEvent>(32)
        val collectors = AtomicInteger()
        override fun events(config: CardioLocationConfig): Flow<CardioLocationEvent> = flow {
            collectors.incrementAndGet()
            try { for (event in events) emit(event) }
            finally { collectors.decrementAndGet() }
        }
    }
    private fun sample(context: android.content.Context) = CardioRouteSample(52.0,21.0,5.0,System.currentTimeMillis(),SystemClock.elapsedRealtime(),
        Settings.Global.getInt(context.contentResolver,Settings.Global.BOOT_COUNT,0))
    private suspend fun await(condition: () -> Boolean) = withTimeout(10000) { while(!condition()) delay(25) }
    private suspend fun awaitSuspend(condition: suspend () -> Boolean) = withTimeout(10000) { while(!condition()) delay(25) }
}
