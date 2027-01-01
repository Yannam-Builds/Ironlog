package com.ironlog.app.ui

import android.os.SystemClock
import android.webkit.WebView
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.ui.screens.cardio.replay.ReplayWebHost
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger

/** Synthetic repository evidence, real production assets/bridge/WebView. No outdoor GPS claim. */
class CardioReplayInstrumentedTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private lateinit var view: WebView
    private fun js(source: String): String {
        val latch = CountDownLatch(1); val result = AtomicReference<String>()
        instrumentation.runOnMainSync { view.evaluateJavascript(source) { result.set(it); latch.countDown() } }
        check(latch.await(10,TimeUnit.SECONDS)) { "Replay JavaScript did not respond" }
        return result.get()
    }
    private fun waitFor(source: String, timeout: Long = 40000) {
        val end = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < end) { if (js(source) == "true") return; SystemClock.sleep(100) }
        error("Replay condition timed out: $source")
    }
    private fun button(label: String) = "Array.from(document.querySelectorAll('button')).find(x=>x.textContent==='$label'||x.getAttribute('aria-label')==='$label')"
    private fun openOptions() {
        js("${button("Map options")}.click();true")
        waitFor("!!document.querySelector('[role=\"dialog\"]')")
    }
    private fun closeOptions(host: ReplayWebHost) {
        instrumentation.runOnMainSync { host.requestBack() }
        waitFor("!document.querySelector('[role=\"dialog\"]')")
    }

    @Test fun productionComposeReplayStaysInsideSystemBars(): Unit = runBlocking {
        check(instrumentation.targetContext.packageName.endsWith(".debug"))
        val repository = CardioRepository()
        val exits = AtomicInteger()
        val uid = "replay-insets-${UUID.randomUUID()}"
        fun clock(i: Int) = CardioClock(1700000000000L+i*5000L,100000L+i*5000L,1)
        repository.prepare(CardioSport.BIKE,clock(0),uid)
        repository.command(CardioCommand(uid,"start",CardioCommandType.START,clock(0)))
        try {
            for (i in 0..20) repository.appendSamples(uid,listOf(CardioRouteSample(45.9763,7.6586+i*0.0006,3.0,
                clock(i).timestampEpochMs,clock(i).elapsedRealtimeMs,1)),clock(i))
            repository.finalize(CardioCommand(uid,"finish",CardioCommandType.FINISH,clock(20)))
            activity.scenario.onActivity { a ->
                a.enableEdgeToEdge()
                a.setContent { com.ironlog.app.ui.context.ThemeProvider {
                    androidx.compose.material3.MaterialTheme {
                        com.ironlog.app.ui.screens.cardio.replay.CardioReplayScreen(uid,RoutePrivacyChoice.FULL_ROUTE,{ exits.incrementAndGet() })
                    }
                } }
            }
            fun findWeb(node: android.view.View): WebView? = if (node is WebView) node else
                (node as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { findWeb(group.getChildAt(it)) } }
            val deadline = SystemClock.elapsedRealtime()+15000
            while (!::view.isInitialized && SystemClock.elapsedRealtime()<deadline) {
                activity.scenario.onActivity { a -> findWeb(a.window.decorView)?.let { view=it } }
                SystemClock.sleep(100)
            }
            check(::view.isInitialized)
            waitFor("!!document.querySelector('[aria-label=\"Replay position\"]')")
            instrumentation.waitForIdleSync()
            activity.scenario.onActivity { a ->
                val decor=a.window.decorView
                val insets=decor.rootWindowInsets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                val location=IntArray(2); view.getLocationOnScreen(location)
                assertTrue("Replay overlaps status bar",location[1]>=insets.top)
                assertTrue("Replay overlaps navigation bar",location[1]+view.height<=decor.height-insets.bottom)
            }
            assertEquals("1",js("Array.from(document.querySelectorAll('button')).filter(x=>x.textContent==='Close replay'||x.getAttribute('aria-label')==='Close replay').length"))
            val mapGeometry = js("(()=>{const m=document.querySelector('.replay-map'),r=m.getBoundingClientRect(),s=getComputedStyle(m);const a=[];for(let e=m;e;e=e.parentElement){const c=getComputedStyle(e);a.push((e.className||e.tagName)+':'+c.position+':'+c.display+':'+e.getBoundingClientRect().height+':'+c.height)};return [r.width,r.height,innerWidth,innerHeight].join(' ')+' | '+a.join(' > ')})()")
            assertEquals("Replay map must fill the WebView viewport: $mapGeometry","true",js("(()=>{const r=document.querySelector('.replay-map').getBoundingClientRect();return r.height>=innerHeight*.95&&r.width>=innerWidth*.95})()"))
            openOptions()
            activity.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("!document.querySelector('[role=\"dialog\"]')")
            assertEquals("Back must dismiss options before exiting replay",0,exits.get())
            instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                java.io.File(instrumentation.targetContext.filesDir,"replay-compose-safe-area.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
                }; bitmap.recycle()
            }
            activity.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            val exitDeadline=SystemClock.elapsedRealtime()+5000
            while (exits.get()==0 && SystemClock.elapsedRealtime()<exitDeadline) SystemClock.sleep(50)
            assertEquals(1,exits.get())
        } finally { repository.delete(uid) }
    }

    @Test fun hundredThousandPointReplayRemainsUsableOnLowMemoryWebView(): Unit = runBlocking {
        check(instrumentation.targetContext.packageName.endsWith(".debug"))
        val count=100000; val uid="replay-stress-${UUID.randomUUID()}"; val store=ObjectBox.store
        val repository=CardioRepository(); val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val failure=AtomicReference<String?>(null); var host:ReplayWebHost?=null
        val duration=(count-1)*1000L; val wall=1700000000000L; val mono=100000L
        val perEdge=CardioMetricsEngine.geodesicMeters(CardioRouteSample(45.97,7.65,3.0,wall,mono,1),CardioRouteSample(45.97,7.65005,3.0,wall+1000,mono+1000,1))
        try {
            // Test-only import fixture: bounded batches, completed identity, no recording ownership changes.
            store.runInTx {
                store.boxFor(CardioSessionEntity::class.java).put(CardioSessionEntity().apply {
                    this.uid=uid; sport="BIKE"; status="COMPLETED"; preparedAtEpochMs=wall; preparedElapsedRealtimeMs=mono; preparedBootCount=1
                    startedAtEpochMs=wall; startedElapsedRealtimeMs=mono; startedBootCount=1
                    endedAtEpochMs=wall+duration; endedElapsedRealtimeMs=mono+duration; endedBootCount=1
                    checkpointEpochMs=wall+duration; checkpointElapsedRealtimeMs=mono+duration; checkpointBootCount=1
                    nextSequence=count.toLong(); gapPending=false; calculationVersion=2; distanceMeters=perEdge*(count-1)
                    elapsedDurationMs=duration; activeDurationMs=duration; movingDurationMs=duration
                    title="Athlete · synthetic stress ride"; imported=true; importSource="isolated-runtime-test"
                })
                for ((index,type) in listOf("START","FINISH","COMPLETE").withIndex()) store.boxFor(CardioSessionEventEntity::class.java).put(CardioSessionEventEntity().apply {
                    identity="$uid-event-$index"; sessionUid=uid; commandUid="event-$index"; orderIndex=index.toLong(); this.type=type
                    timestampEpochMs=wall+if(index==0)0L else duration; elapsedRealtimeMs=mono+if(index==0)0L else duration; bootCount=1
                })
                for (offset in 0 until count step 1000) store.boxFor(CardioTrackPointEntity::class.java).put((offset until minOf(count,offset+1000)).map { i -> CardioTrackPointEntity().apply {
                    identity="$uid-point-$i"; sampleIdentity="$uid-sample-$i"; sessionUid=uid; sequence=i.toLong(); segmentIndex=0
                    timestampEpochMs=wall+i*1000L; elapsedRealtimeMs=mono+i*1000L; bootCount=1
                    latitude=45.97; longitude=7.65+i*.00005; accuracyMeters=3.0; quality="ACCEPTED"; qualityVersion=1
                } })
            }
            val started=SystemClock.elapsedRealtime()
            activity.scenario.onActivity { a -> host=ReplayWebHost(uid,RoutePrivacyChoice.ENDPOINT_HIDDEN,a.cacheDir,scope,{}, {null},{},{failure.set(it)},{})
                view=host!!.create(a); a.setContentView(view) }
            waitFor("!!document.querySelector('[aria-label=\"Replay position\"]')",120000)
            assertNull(failure.get())
            waitFor("!!document.querySelector('[data-full-route-outline=\"ready\"]')",120000)
            val readyMs=SystemClock.elapsedRealtime()-started
            openOptions()
            js("""(()=>{const x=document.querySelector('[aria-label="Replay position"]');Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(x,'${duration/2}');x.dispatchEvent(new Event('input',{bubbles:true}));const c=document.querySelector('[aria-label="Camera mode"]');c.value='overview';c.dispatchEvent(new Event('change',{bubbles:true}));return true})()""")
            closeOptions(host!!)
            waitFor("Number(document.querySelector('[aria-label=\"Replay position\"]').value)===${duration/2}")
            js("${button("Play")}.click();true"); waitFor("!!document.querySelector('[aria-label=\"Pause replay\"]')")
            js("${button("Pause")}.click();true"); waitFor("!!document.querySelector('[aria-label=\"Play replay\"]')")
            assertEquals("1",js("document.querySelectorAll('canvas').length")); assertNull(failure.get())
            val report=JSONObject().put("syntheticGps",true).put("samples",count).put("readyMs",readyMs)
                .put("appPssKiB",android.os.Debug.getPss()).put("memoryScope","app PSS excludes isolated WebView renderer")
                .put("fullOutline",true).put("singleCanvas",true)
            java.io.File(instrumentation.targetContext.filesDir,"replay-stress-runtime.json").writeText(report.toString())
            js("window.scrollTo(0,0);true")
            instrumentation.uiAutomation.takeScreenshot()?.let { bitmap -> java.io.File(instrumentation.targetContext.filesDir,"replay-stress-runtime.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bitmap.recycle() }
        } finally {
            instrumentation.runOnMainSync { if (::view.isInitialized) (view.parent as? ViewGroup)?.removeView(view); host?.close() }
            scope.cancel(); repository.delete(uid)
        }
    }

    @Test fun productionReplayStreamsControlsSuspendsAndRestoresWithoutMutatingActivity(): Unit = runBlocking {
        check(instrumentation.targetContext.packageName.endsWith(".debug"))
        val repository = CardioRepository(); val uid = "replay-synthetic-${UUID.randomUUID()}"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val savedState = AtomicReference<String?>(null); val failure = AtomicReference<String?>(null)
        var host: ReplayWebHost? = null
        fun clock(i: Int) = CardioClock(1700000000000L+i*5000L,100000L+i*5000L,1)
        repository.prepare(CardioSport.BIKE,clock(0),uid)
        repository.command(CardioCommand(uid,"start",CardioCommandType.START,clock(0)))
        try {
            for (i in 0..20) repository.appendSamples(uid,listOf(CardioRouteSample(45.9763,7.6586+i*0.0006,3.0,
                clock(i).timestampEpochMs,clock(i).elapsedRealtimeMs,1,100.0+i,2.0)),clock(i))
            repository.finalize(CardioCommand(uid,"finish",CardioCommandType.FINISH,clock(20)))
            val before = requireNotNull(repository.activity(uid)); val points = repository.points(uid)
            fun attach() = activity.scenario.onActivity { a ->
                host = ReplayWebHost(uid,RoutePrivacyChoice.ENDPOINT_HIDDEN,a.cacheDir,scope,
                    { savedState.set(it) }, { savedState.get() }, {}, { failure.set(it) }, {})
                view = host!!.create(a); a.setContentView(view)
            }
            attach()
            waitFor("!!document.querySelector('[aria-label=\"Replay position\"]')")
            assertNull(failure.get())
            js("""(()=>{const x=document.querySelector('[aria-label="Replay position"]');Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(x,'50000');x.dispatchEvent(new Event('input',{bubbles:true}));return true})()""")
            waitFor("document.querySelector('[aria-label=\"Replay position\"]').value==='50000'")
            openOptions()
            for (rate in listOf("0.5","1","2","5","10")) {
                js("""(()=>{const x=document.querySelector('[aria-label="Playback speed"]');x.value='$rate';x.dispatchEvent(new Event('change',{bubbles:true}));return true})()""")
                waitFor("document.querySelector('[aria-label=\"Playback speed\"]').value==='$rate'")
            }
            closeOptions(host!!)
            js("${button("3D terrain")}.click();true")
            waitFor("document.querySelector('[aria-label=\"Replay position\"]').value==='50000'")
            waitFor("!!document.querySelector('[data-terrain-state=\"ready\"]')",45000)
            val actualTerrain = js("Number(document.querySelector('[data-terrain-state=\"ready\"]').dataset.terrainElevationM)").toDouble()
            assertTrue("Production WebView must load genuine terrain",actualTerrain>500)
            js("${button("2D map")}.click();true")
            js("${button("Play")}.click();true")
            waitFor("!!document.querySelector('[aria-label=\"Pause replay\"]')")
            instrumentation.runOnMainSync { host!!.pause(); host!!.resume() }
            waitFor("!!document.querySelector('[aria-label=\"Play replay\"]')")
            assertNull(failure.get())
            val paused = js("Number(document.querySelector('[aria-label=\"Replay position\"]').value)")
            SystemClock.sleep(200)
            assertEquals(paused,js("Number(document.querySelector('[aria-label=\"Replay position\"]').value)"))
            check(savedState.get() != null)
            val state = JSONObject(savedState.get()!!)
            instrumentation.runOnMainSync { (view.parent as? ViewGroup)?.removeView(view); host!!.close() }
            attach()
            waitFor("!!document.querySelector('[aria-label=\"Replay position\"]')")
            waitFor("Number(document.querySelector('[aria-label=\"Replay position\"]').value)===${state.getLong("positionMs")}")
            openOptions()
            assertEquals("\"10\"",js("document.querySelector('[aria-label=\"Playback speed\"]').value"))
            closeOptions(host!!)
            assertEquals("true",js("!!document.querySelector('[aria-label=\"Play replay\"]')"))
            assertEquals(before,repository.activity(uid)); assertEquals(points,repository.points(uid))
            js("window.scrollTo(0,0);true")
            instrumentation.uiAutomation.takeScreenshot()?.let { bitmap -> java.io.File(instrumentation.targetContext.filesDir,"replay-production-runtime.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bitmap.recycle() }
            val file = java.io.File(instrumentation.targetContext.filesDir,"replay-production-runtime.json")
            file.writeText(JSONObject().put("syntheticGps",true).put("positionMs",state.getLong("positionMs"))
                .put("ratesChecked",5).put("hostRecreated",true).put("savedEvidenceUnchanged",true).put("actualTerrainHeightM",actualTerrain).toString())
        } finally {
            instrumentation.runOnMainSync { if (::view.isInitialized) (view.parent as? ViewGroup)?.removeView(view); host?.close() }
            scope.cancel(); repository.delete(uid)
        }
    }
}
