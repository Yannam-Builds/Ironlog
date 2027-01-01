package com.ironlog.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.components.map.MapCoordinate
import com.ironlog.app.ui.screens.cardio.CardioPrivateRoutePreview
import com.ironlog.app.ui.screens.cardio.rememberPrivateRoutePreview
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class CardioPrivateRoutePreviewInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun routeCacheSurvivesTimerTicksAndRepeatedDialogOpening() {
        val points = mutableStateOf(route(21.0))
        val tick = mutableIntStateOf(0)
        val dialog = mutableStateOf(false)
        val calls = AtomicInteger()
        lateinit var preview: State<CardioPrivateRoutePreview>
        compose.setContent { MaterialTheme {
            preview = rememberPrivateRoutePreview(points.value, redact = { evidence ->
                assertNotEquals(android.os.Looper.getMainLooper(), android.os.Looper.myLooper())
                calls.incrementAndGet()
                listOf(evidence.map { MapCoordinate(it.sample.latitude, it.sample.longitude) })
            })
            Text("${preview.value} · tick ${tick.intValue}")
            if (dialog.value) AlertDialog(onDismissRequest = { dialog.value = false },
                title = { Text("Choose location privacy") }, text = { Text(preview.value.toString()) },
                confirmButton = { TextButton(onClick = { dialog.value = false }) { Text("Cancel") } })
        } }
        compose.waitUntil(10000) { preview.value is CardioPrivateRoutePreview.Ready }
        assertEquals(1, calls.get())
        repeat(10) {
            compose.runOnIdle { tick.intValue++; dialog.value = true }
            compose.runOnIdle { tick.intValue++; dialog.value = false }
        }
        compose.runOnIdle { points.value = points.value.toList() }
        compose.runOnIdle { assertEquals(1, calls.get()) }
        compose.runOnIdle { points.value = route(22.0) }
        compose.waitUntil(10000) { (preview.value as? CardioPrivateRoutePreview.Ready)?.segments?.firstOrNull()?.firstOrNull()?.longitude == 22.0 }
        compose.runOnIdle { assertEquals(2, calls.get()) }
    }

    @Test fun failedComputationStopsLoadingAndExplicitRetryRecomputesSameEvidence() {
        val calls = AtomicInteger()
        val retry = mutableIntStateOf(0)
        val points = route(21.0)
        lateinit var preview: State<CardioPrivateRoutePreview>
        compose.setContent {
            preview = rememberPrivateRoutePreview(points, retry.intValue, redact = {
                if (calls.incrementAndGet() == 1) error("synthetic redaction failure")
                emptyList()
            })
            Text(preview.value.toString())
        }
        compose.waitUntil(10000) { preview.value is CardioPrivateRoutePreview.Failed }
        compose.runOnIdle {
            assertEquals(1, calls.get())
            assertTrue((preview.value as CardioPrivateRoutePreview.Failed).message.contains("Try again"))
            retry.intValue++
        }
        compose.waitUntil(10000) { preview.value is CardioPrivateRoutePreview.Ready }
        compose.runOnIdle {
            assertEquals(2, calls.get())
            assertTrue((preview.value as CardioPrivateRoutePreview.Ready).segments.isEmpty())
        }
    }

    @Test fun replacementRouteCannotPublishOldPrivateGeometryAfterCancellation() {
        val releaseOld = CompletableDeferred<Unit>()
        val oldStarted = CompletableDeferred<Unit>()
        val points = mutableStateOf(route(21.0))
        lateinit var preview: State<CardioPrivateRoutePreview>
        compose.setContent {
            preview = rememberPrivateRoutePreview(points.value, redact = { evidence ->
                if (evidence.first().sample.longitude == 21.0) {
                    oldStarted.complete(Unit)
                    releaseOld.await()
                }
                listOf(evidence.map { MapCoordinate(it.sample.latitude, it.sample.longitude) })
            })
            Text(preview.value.toString())
        }
        compose.waitUntil(10000) { oldStarted.isCompleted }
        compose.runOnIdle { points.value = route(22.0) }
        compose.waitUntil(10000) { (preview.value as? CardioPrivateRoutePreview.Ready)?.segments?.firstOrNull()?.firstOrNull()?.longitude == 22.0 }
        compose.runOnIdle { releaseOld.complete(Unit) }
        compose.runOnIdle { assertEquals(22.0, (preview.value as CardioPrivateRoutePreview.Ready).segments.first().first().longitude, 0.0) }
    }

    private fun route(longitude: Double) = listOf(CardioTrackPoint("preview", 0, 0,
        CardioRouteSample(52.0, longitude, 5.0, 100000, 1000, 1), CardioPointQuality.ACCEPTED))
}
