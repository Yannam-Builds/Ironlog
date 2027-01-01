package com.ironlog.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Packaged test assets only. Synthetic Alpine viewport; no activity or location data. */
class CardioReplayCapabilityTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val diagnostics = Collections.synchronizedList(mutableListOf<String>())
    private lateinit var webView: WebView

    private fun safe(value: String): String = value
        .replace(Regex("https?://[^\\s\\\"']+"), "[resource-url]")
        .replace(Regex("[\\r\\n\\t]"), " ").take(400)

    private fun blocked() = WebResourceResponse("text/plain", "UTF-8", 403,
        "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun permitted(uri: Uri): Boolean = uri.scheme == "https" &&
        uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
        uri.host in setOf("tiles.openfreemap.org", "tiles.mapterhorn.com")

    private fun evaluate(script: String): String {
        val done = CountDownLatch(1)
        val value = AtomicReference("null")
        instrumentation.runOnMainSync {
            webView.evaluateJavascript(script) { result -> value.set(result); done.countDown() }
        }
        check(done.await(15, TimeUnit.SECONDS)) { "WebView JavaScript evaluation timed out" }
        return value.get()
    }

    private fun snapshot(): JSONObject {
        val raw = evaluate("""
            (function() {
              var c = document.querySelector('#map canvas');
              var gl = c && (c.getContext('webgl2') || c.getContext('webgl') || c.getContext('experimental-webgl'));
              var d = document.documentElement.dataset;
              return {ready:d.mapReady === 'true', terrain:d.terrainLoaded === 'true',
                height:Number(d.terrainHeightMeters || 0), canvases:document.querySelectorAll('#map canvas').length,
                status:(document.querySelector('#status') || {}).value || '',
                twoD:document.querySelector('#two-d') && document.querySelector('#two-d').getAttribute('aria-pressed'),
                threeD:document.querySelector('#three-d') && document.querySelector('#three-d').getAttribute('aria-pressed'),
                glVersion:gl ? gl.getParameter(gl.VERSION) : null,
                glRenderer:gl ? gl.getParameter(gl.RENDERER) : null,
                contextLost:gl ? gl.isContextLost() : true,
                userAgent:navigator.userAgent};
            })()
        """.trimIndent())
        return if (raw == "null") JSONObject() else JSONObject(raw)
    }

    private fun awaitSnapshot(label: String, timeoutMs: Long, accept: (JSONObject) -> Boolean): JSONObject {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var last = JSONObject()
        while (SystemClock.elapsedRealtime() < deadline) {
            last = snapshot()
            if (accept(last)) return last
            Thread.sleep(250)
        }
        fail("$label timed out: $last; diagnostics=${synchronized(diagnostics) { diagnostics.toList() }}")
        return last
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Test fun bundledTerrainActuallyLoadsAndSurvivesTwentyModeChanges() {
        check(instrumentation.targetContext.packageName.endsWith(".debug"))
        val report = JSONObject().put("fixture", "synthetic-alpine-viewport")
            .put("webViewVersion", WebView.getCurrentWebViewPackage()?.versionName ?: "unknown")
            .put("webViewPackage", WebView.getCurrentWebViewPackage()?.packageName ?: "unknown")
        val output = File(instrumentation.targetContext.getExternalFilesDir(null), "replay-capability").apply { mkdirs() }
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(instrumentation.context))
            .build()
        val started = SystemClock.elapsedRealtime()
        try {
            activity.scenario.onActivity { host ->
                host.window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                webView = WebView(host).apply {
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    settings.setGeolocationEnabled(false)
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val uri = request.url
                            if (uri.scheme == "https" && uri.host == "appassets.androidplatform.net" &&
                                uri.path.orEmpty().startsWith("/assets/replay-capability/")) {
                                return loader.shouldInterceptRequest(uri) ?: blocked()
                            }
                            if (permitted(uri)) return null
                            diagnostics.add("Blocked resource origin: ${safe(uri.host.orEmpty())}")
                            return blocked()
                        }
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                            diagnostics.add("Resource error ${error.errorCode}: ${safe(error.description.toString())}")
                        }
                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                            diagnostics.add("HTTP ${response.statusCode} at ${safe(request.url.host.orEmpty())}")
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR ||
                                message.messageLevel() == ConsoleMessage.MessageLevel.WARNING) {
                                diagnostics.add("${message.messageLevel()}: ${safe(message.message())}")
                            }
                            return true
                        }
                    }
                }
                host.setContentView(webView, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                webView.loadUrl("https://appassets.androidplatform.net/assets/replay-capability/replay.html")
            }
            val ready = awaitSnapshot("Real GL map startup", 90_000) { it.optBoolean("ready") }
            report.put("startupMs", SystemClock.elapsedRealtime() - started).put("initial", ready)
            instrumentation.runOnMainSync { assertTrue("WebView must be hardware accelerated", webView.isHardwareAccelerated) }
            assertFalse("GL context unavailable", ready.optBoolean("contextLost", true))
            evaluate("document.querySelector('#three-d').click()")
            val terrain = awaitSnapshot("Real mountain DEM elevation", 60_000) {
                it.optBoolean("terrain") && it.optDouble("height", 0.0) > 500
            }
            report.put("terrain", terrain)
            repeat(20) { index ->
                val id = if (index % 2 == 0) "two-d" else "three-d"
                // The 2D button updates synchronously, before MapLibre has reloaded its style.
                // Allow the viewport to settle before the fixture checks isStyleLoaded() on 3D entry.
                if (id == "three-d") Thread.sleep(1500)
                evaluate("document.querySelector('#$id').click()")
                val switched = awaitSnapshot("Mode change ${index + 1}", 45_000) {
                    it.optInt("canvases") == 1 && !it.optBoolean("contextLost", true) &&
                        if (id == "two-d") it.optString("twoD") == "true" && !it.optBoolean("terrain")
                        else it.optString("threeD") == "true" && it.optBoolean("terrain") && it.optDouble("height", 0.0) > 500
                }
                report.put("lastMode", switched).put("modeChanges", index + 1)
            }
            assertEquals(1, snapshot().optInt("canvases"))
            report.put("passed", true)
        } catch (failure: Throwable) {
            report.put("passed", false).put("failure", safe(failure.message.orEmpty()))
            throw failure
        } finally {
            if (::webView.isInitialized) {
                runCatching { report.put("final", snapshot()) }
                instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                    File(output, "terrain.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                }
                instrumentation.runOnMainSync {
                    webView.stopLoading()
                    // pagehide tears down MapLibre's map and workers before WebView destruction.
                    webView.loadUrl("about:blank")
                }
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    (webView.parent as? ViewGroup)?.removeView(webView)
                    webView.removeAllViews()
                    webView.destroy()
                }
            }
            report.put("elapsedMs", SystemClock.elapsedRealtime() - started)
                .put("diagnostics", org.json.JSONArray(synchronized(diagnostics) { diagnostics.toList() }))
            File(output, "report.json").writeText(report.toString(2))
        }
    }
}
