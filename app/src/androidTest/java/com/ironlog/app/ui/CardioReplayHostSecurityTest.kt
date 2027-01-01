package com.ironlog.app.ui
import android.webkit.WebSettings
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.ui.screens.cardio.replay.ReplayWebHost
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
class CardioReplayHostSecurityTest {
    @get:Rule val activity=ActivityScenarioRule(ComponentActivity::class.java)
    @Test fun productionWebViewDeniesDeviceCapabilitiesAndDisposesIdempotently() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        assertTrue(instrumentation.targetContext.packageName.endsWith(".debug"))
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        activity.scenario.onActivity { a ->
            val host=ReplayWebHost("synthetic-security",RoutePrivacyChoice.ENDPOINT_HIDDEN,a.cacheDir,scope,{}, { null },{}, {},{})
            val view=host.create(a)
            a.setContentView(view)
            view.stopLoading()
            assertFalse(view.settings.allowFileAccess)
            assertFalse(view.settings.allowContentAccess)
            assertFalse(view.settings.domStorageEnabled)
            assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW,view.settings.mixedContentMode)
            assertFalse(view.settings.javaScriptCanOpenWindowsAutomatically)
            assertFalse(view.settings.supportMultipleWindows())
            host.pause(); host.resume(); host.pause()
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            host.close(); host.close()
            assertThrows(IllegalStateException::class.java) { host.create(a) }
        }
        scope.cancel()
    }
}
