package com.ironlog.app.ui.screens.cardio.replay

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.*
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.LocalTypographySelection
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

private val replayGeneration = AtomicLong(System.currentTimeMillis())

@Composable
fun CardioReplayScreen(uid: String, privacy: RoutePrivacyChoice, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var error by remember(uid,privacy) { mutableStateOf<String?>(null) }
    var state by rememberSaveable(uid,privacy.name) { mutableStateOf<String?>(null) }
    var loading by remember(uid,privacy) { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    val latestBack by rememberUpdatedState(onBack)
    val colors = useTheme()
    val typography = LocalTypographySelection.current
    fun hex(color: androidx.compose.ui.graphics.Color) = java.lang.String.format(java.util.Locale.ROOT,"#%06x",color.toArgb() and 0xffffff)
    val appearance by rememberUpdatedState(JSONObject().apply {
        put("background",hex(colors.bg)); put("text",hex(colors.text)); put("subtext",hex(colors.subtext))
        put("accent",hex(colors.accent)); put("card",hex(colors.card)); put("cardBorder",hex(colors.cardBorder))
        put("fontId",typography.fontId)
        put("weights",JSONObject().apply { for (weight in listOf(400,500,600,650,700,750,800,900)) put(weight.toString(),typography.weightFor(weight)) })
    })
    val host = remember(uid,privacy,retry) { ReplayWebHost(uid,privacy,context.cacheDir,scope,
        onState = { state = it }, restore = { state }, onClose = { latestBack() },
        onFailure = { loading = false; error = it }, onLoaded = { loading = false }, appearance = { appearance }) }
    BackHandler {
        if (loading || error != null) latestBack() else host.requestBack()
    }
    DisposableEffect(host,lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) host.pause()
            if (event == Lifecycle.Event.ON_RESUME) host.resume()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); host.close() }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // Once ready, the shared player owns its accessible close control.
        if (loading || error != null) TextButton(onClick = { latestBack() }) { Text("Close replay") }
        if (error != null) {
            Text(error!!,Modifier.padding(16.dp))
            Text("The saved activity and its existing route view remain available.",Modifier.padding(16.dp))
            TextButton(onClick = { error = null; loading = true; retry++ }) { Text("Retry replay") }
            TextButton(onClick = { latestBack() }) { Text("Return to activity") }
        } else {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            AndroidView(factory = { host.create(it) }, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** Read-only capability: the bridge accepts readiness, acknowledgements, view state and close only.
 * It never exposes repository methods, credentials, raw file paths, or writable native commands. */
class ReplayWebHost(
    private val uid: String,
    private val privacy: RoutePrivacyChoice,
    private val cacheDir: File,
    private val parentScope: CoroutineScope,
    private val onState: (String) -> Unit,
    private val restore: () -> String?,
    private val onClose: () -> Unit,
    private val onFailure: (String) -> Unit,
    private val onLoaded: () -> Unit,
    private val appearance: () -> JSONObject? = { null },
) {
    private val generation = replayGeneration.incrementAndGet()
    private var webView: WebView? = null
    private var reply: JavaScriptReplyProxy? = null
    private var transfer: Job? = null
    private var readyTimeout: Job? = null
    private val acknowledgements = ReplayAcknowledgements(uid,generation)
    private val ack = Channel<Unit>(1)
    private var closed = false
    private var started = false
    private var paused = false
    private var spool: File? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun create(context: android.content.Context): WebView {
        check(webView == null && !closed)
        val view = WebView(context)
        webView = view
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/",WebViewAssetLoader.AssetsPathHandler(context)).build()
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            textZoom = (context.resources.configuration.fontScale * 100).toInt().coerceIn(50,300)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view,false)
        view.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) { callback?.invoke(origin,false,false) }
            override fun onPermissionRequest(request: PermissionRequest?) { request?.deny() }
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!closed && request.isForMainFrame && request.hasGesture() && ReplayWebSecurity.externalCreditAllowed(request.url.toString())) {
                    runCatching { view.context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,request.url).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                return true // No external page ever inherits the embedded native bridge.
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (url != ReplayWebSecurity.PLAYER_URL) { view.stopLoading(); fail("Replay blocked an unexpected navigation.") }
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val url = request.url.toString()
                if (request.method != "GET") return blocked()
                return when {
                    ReplayWebSecurity.localAssetAllowed(url) -> loader.shouldInterceptRequest(request.url) ?: blocked()
                    !request.isForMainFrame && ReplayWebSecurity.providerAllowed(url) -> provider(url)
                    else -> blocked()
                }
            }
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) { handler.cancel() }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fail("Replay assets could not be loaded. Return to the saved route view or retry.")
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                fail("Replay graphics stopped. Return to the saved route view or retry."); return true
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(view,"IronLogReplay",setOf(ReplayWebSecurity.ORIGIN)) { _, message, origin, mainFrame, proxy ->
                if (closed || !mainFrame || origin.toString().trimEnd('/') != ReplayWebSecurity.ORIGIN) return@addWebMessageListener
                if (message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
                val data = message.data ?: return@addWebMessageListener
                if (data.toByteArray(Charsets.UTF_8).size > 4096) return@addWebMessageListener
                val value = runCatching { JSONObject(data) }.getOrNull() ?: return@addWebMessageListener
                val type = value.opt("type") as? String ?: return@addWebMessageListener
                if (type == "ready") {
                    if (ReplayWebSecurity.bridgeInteger(value.opt("protocolVersion")) == 1L && !started) { started = true; readyTimeout?.cancel(); reply = proxy; load() }
                    return@addWebMessageListener
                }
                if ((value.opt("sourceId") as? String) != uid || ReplayWebSecurity.bridgeInteger(value.opt("generation")) != generation) return@addWebMessageListener
                when (type) {
                    "ack" -> ReplayWebSecurity.bridgeInteger(value.opt("chunkIndex"),-1)?.takeIf { it <= Int.MAX_VALUE }?.let { index -> if (acknowledgements.acknowledge(uid,generation,index.toInt())) ack.trySend(Unit) }
                    "state" -> validatedState(value.optJSONObject("state"))?.let(onState)
                    "close" -> onClose()
                    "error" -> fail("Replay is unavailable for this activity or graphics context. The saved route view remains available.")
                }
            }
        } else {
            onFailure("Replay is unavailable in this Android System WebView. Update WebView or use the saved route view.")
            return view
        }
        readyTimeout = parentScope.launch { delay(30_000); if (!started && !closed) fail("Replay player did not start. Retry or use the saved route view.") }
        view.loadUrl(ReplayWebSecurity.PLAYER_URL)
        return view
    }

    private fun load() {
        transfer = parentScope.launch {
            try {
                val coroutine = currentCoroutineContext()
                val prepared = withContext(Dispatchers.IO) {
                    // Process death can leave an owned spool behind. Never remove unrelated cache files.
                    val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
                    cacheDir.listFiles()?.filter { it.name.startsWith("replay-") && it.name.endsWith(".packets") && it.isFile && it.lastModified() < cutoff && it.canonicalFile.parentFile == cacheDir.canonicalFile }?.forEach { it.delete() }
                    val file = File.createTempFile("replay-",".packets",cacheDir)
                    spool = file
                    try {
                        val header = file.bufferedWriter(Charsets.UTF_8).use { writer ->
                            CardioRepository().readReplaySnapshot(uid) { activity,page ->
                                ReplayPagedEvidence.write(activity,generation,privacy,page,writer) { coroutine.ensureActive() }
                            }
                        }
                        file to header
                    } catch (failure: Throwable) { file.delete(); throw failure }
                }
                suspend fun sendAwait(value: String, index: Int) {
                    ensureActive(); check(!closed)
                    acknowledgements.expect(index)
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                        reply?.postMessage(value) ?: error("Replay player disconnected")
                    } else error("Web messaging unavailable")
                    withTimeout(20_000) { ack.receive() }
                }
                sendAwait(JSONObject().put("type","begin").put("header",JSONObject(prepared.second.toString())).toString(),-1)
                appearance()?.let { post("appearance",JSONObject().put("appearance",it)) }
                withContext(Dispatchers.IO) {
                    prepared.first.bufferedReader(Charsets.UTF_8).use { reader ->
                        var index = 0
                        while (true) {
                            ensureActive()
                            val line = reader.readLine() ?: break
                            require(line.toByteArray(Charsets.UTF_8).size <= ReplayPagedEvidence.MAX_MESSAGE_BYTES)
                            withContext(Dispatchers.Main) { sendAwait(line,index++) }
                        }
                    }
                }
                post("end")
                restore()?.let { saved -> validatedState(runCatching { JSONObject(saved) }.getOrNull())?.let {
                    post("restore",JSONObject().put("state",JSONObject(it)))
                } }
                if (paused) post("suspend")
                onLoaded()
            } catch (_: TimeoutCancellationException) { fail("Replay player stopped responding. Retry or return to the saved route view.") }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(if (failure is TimeoutCancellationException) "Replay player stopped responding. Retry or return to the saved route view." else failure.message?.takeIf { it.length < 160 && !it.contains("/") } ?: "Replay could not load this saved activity.") }
            finally { withContext(NonCancellable + Dispatchers.IO) { spool?.delete(); spool = null } }
        }
    }
    private fun post(type: String, extra: JSONObject = JSONObject()) {
        if (!closed && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) reply?.postMessage(extra.put("type",type).put("sourceId",uid).put("generation",generation).toString())
    }
    /** Read-only UI back: dismiss player surfaces before leaving the saved activity. */
    fun requestBack() { post("back") }
    fun pause() { paused = true; post("suspend"); webView?.onPause() }
    fun resume() { paused = false; webView?.onResume() }
    private fun fail(message: String) { if (!closed) { transfer?.cancel(); webView?.stopLoading(); webView?.onPause(); onFailure(message) } }
    fun close() {
        if (closed) return
        post("suspend"); closed = true; acknowledgements.close(); ack.close(); transfer?.cancel(); readyTimeout?.cancel()
        webView?.let { view ->
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) WebViewCompat.removeWebMessageListener(view,"IronLogReplay")
            view.stopLoading(); view.loadUrl("about:blank"); view.removeAllViews(); view.destroy()
        }
        webView = null; reply = null
    }
    companion object {
        fun validatedState(state: JSONObject?): String? {
            state ?: return null
            if (state.keys().asSequence().toSet() != setOf("positionMs","rate","visualization","cameraMode") || state.opt("positionMs") !is Number || state.opt("rate") !is Number) return null
            val position = state.optDouble("positionMs",Double.NaN)
            val rate = state.optDouble("rate",Double.NaN)
            if (!position.isFinite() || position < 0 || position > 9007199254740991.0 || position % 1.0 != 0.0 || rate !in setOf(0.5,1.0,2.0,5.0,10.0)) return null
            val visualization = state.optString("visualization")
            val camera = state.optString("cameraMode")
            if (visualization !in setOf("2d","3d") || camera !in setOf("follow","free","overview","cinematic")) return null
            return JSONObject().put("positionMs",position.toLong()).put("rate",rate).put("visualization",visualization).put("cameraMode",camera).toString()
        }
        private fun blocked() = WebResourceResponse("text/plain","UTF-8",403,"Forbidden",emptyMap(),ByteArrayInputStream(ByteArray(0)))
        /** Follow no redirects: otherwise an allowed provider could redirect outside the allowlist. */
        private fun provider(url: String): WebResourceResponse {
            var connection: HttpURLConnection? = null
            return try {
                connection = URL(url).openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000; connection.readTimeout = 15_000
                connection.setRequestProperty("Origin",ReplayWebSecurity.ORIGIN)
                val code = connection.responseCode
                if (code != 200) { connection.disconnect(); blocked() }
                else {
                    val active = connection
                    val stream = object : FilterInputStream(connection.inputStream) { override fun close() { try { super.close() } finally { active.disconnect() } } }
                    WebResourceResponse(connection.contentType?.substringBefore(';') ?: "application/octet-stream","UTF-8",200,"OK",mapOf("Access-Control-Allow-Origin" to ReplayWebSecurity.ORIGIN,"Cache-Control" to "no-store"),stream)
                }
            } catch (_: Exception) { connection?.disconnect(); blocked() }
        }
    }
}
