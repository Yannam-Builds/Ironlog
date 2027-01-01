package com.ironlog.app.services.island

import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.services.ACTIVE_WORKOUT_LIVE_KEYS
import com.ironlog.app.services.ActiveWorkoutLive
import com.ironlog.app.services.RestLengthTracker
import com.ironlog.app.services.activeWorkoutLive
import com.ironlog.app.ui.components.rememberWorkoutMotionAllowed
import androidx.compose.runtime.collectAsState
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.android.asCoroutineDispatcher
import timber.log.Timber

/**
 * IronLog's own system-wide workout island: a small black pill hugging the camera cutout, drawn over every app
 * with TYPE_APPLICATION_OVERLAY while a strength workout's foreground service runs. Written from scratch on the
 * public Android overlay APIs (no third-party island code). Every public call may come from any thread; all
 * window work is posted to the main looper. Failures are logged and leave the workout untouched.
 */
internal class WorkoutIslandController(
    private val context: Context,
    private val actions: Actions,
) {
    interface Actions {
        fun openWorkout()
        fun addThirtySeconds(rest: ActiveWorkoutLive)
        fun skipRest(rest: ActiveWorkoutLive)
        fun accentColor(): Int
    }

    private val main = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val restTracker = RestLengthTracker()

    private var islandView: ComposeView? = null
    private var islandOwner: OverlayLifecycleOwner? = null
    private var takeoverView: ComposeView? = null
    private var takeoverOwner: OverlayLifecycleOwner? = null
    private var scope: CoroutineScope? = null
    private var collapseJob: Job? = null

    private var live by mutableStateOf(ActiveWorkoutLive())
    private var balancedRendering by mutableStateOf(true)
    private var mode by mutableStateOf(IslandMode.COMPACT)

    fun start() = main.post { runCatching { startOnMain() }.onFailure { Timber.w(it, "Workout island could not start") } }

    fun stop() = main.post { stopOnMain() }

    /** Called once per claimed rest completion by the workout service. */
    fun onRestComplete() = main.post {
        if (islandView == null) return@post
        runCatching {
            showFor(IslandMode.REST_DONE, 8_000L)
            val settings = WorkoutIslandPrefs.current(context)
            val allowed = restTakeoverAllowed(
                settings = settings,
                overlayGranted = WorkoutIslandPrefs.canDrawOverlays(context),
                interactiveAndUnlocked = interactiveAndUnlocked(),
                inCall = inCall(),
                appInForeground = appInForeground(),
            )
            if (allowed) showTakeover()
        }.onFailure { Timber.w(it, "Workout island rest completion failed") }
    }

    private fun startOnMain() {
        val settings = WorkoutIslandPrefs.current(context)
        if (!workoutIslandShouldShow(settings, WorkoutIslandPrefs.canDrawOverlays(context))) {
            stopOnMain()
            return
        }
        if (islandView != null) return
        val newScope = CoroutineScope(SupervisorJob() + main.asCoroutineDispatcher())
        scope = newScope
        newScope.launch {
            SettingsRepository().observeStrings(ACTIVE_WORKOUT_LIVE_KEYS + "ironlog_settings").collectLatest { values ->
                live = activeWorkoutLive(values)
                balancedRendering = runCatching {
                    JSONObject(values["ironlog_settings"].orEmpty()).optString("performanceMode") != "battery"
                }.getOrDefault(true)
                if (!live.active) stopOnMain()
            }
        }
        // Turning the island off in Settings removes it immediately.
        newScope.launch {
            WorkoutIslandPrefs.settings(context).collectLatest { s ->
                if (!workoutIslandShouldShow(s, WorkoutIslandPrefs.canDrawOverlays(context))) stopOnMain()
            }
        }
        val geometry = islandGeometry()
        val owner = OverlayLifecycleOwner()
        val view = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val settings by WorkoutIslandPrefs.settings(context).collectAsState()
                val motion = rememberWorkoutMotionAllowed(balancedRendering)
                val displayedWorkout = live
                WorkoutIsland(
                    live = displayedWorkout,
                    mode = mode,
                    accent = Color(actions.accentColor()),
                    geometry = geometry.first,
                    motion = motion,
                    motionSettings = settings.motion,
                    restTracker = restTracker,
                    // Owner choice: the pill never expands on tap; a tap opens the workout. It grows only when rest ends.
                    onOpen = { collapse(); actions.openWorkout() },
                    onDismiss = { collapse() },
                    onExtendRest = { actions.addThirtySeconds(displayedWorkout) },
                    onSkipRest = { actions.skipRest(displayedWorkout) },
                )
            }
        }
        owner.attach(view)
        windowManager.addView(view, islandParams(geometry.second))
        islandView = view
        islandOwner = owner
    }

    private fun stopOnMain() {
        collapseJob?.cancel()
        collapseJob = null
        removeTakeover()
        islandView?.let { view -> runCatching { windowManager.removeView(view) } }
        islandOwner?.destroy()
        islandView = null
        islandOwner = null
        scope?.cancel()
        scope = null
        mode = IslandMode.COMPACT
    }

    private fun showFor(target: IslandMode, millis: Long) {
        mode = target
        setTouchable(true)
        collapseJob?.cancel()
        collapseJob = scope?.launch {
            delay(millis)
            collapse()
        }
    }

    private fun collapse() {
        collapseJob?.cancel()
        mode = IslandMode.COMPACT
    }

    private fun setTouchable(touchable: Boolean) {
        val view = islandView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val flags = if (touchable) params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (flags != params.flags) {
            params.flags = flags
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun showTakeover() {
        if (takeoverView != null) return
        val owner = OverlayLifecycleOwner()
        val view = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                RestTakeover(
                    live = live,
                    accent = Color(actions.accentColor()),
                    autoCloseSeconds = TAKEOVER_AUTO_CLOSE_SECONDS,
                    onOpen = { removeTakeover(); collapse(); actions.openWorkout() },
                    onDismiss = { removeTakeover() },
                )
            }
        }
        owner.attach(view)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        windowManager.addView(view, params)
        takeoverView = view
        takeoverOwner = owner
    }

    private fun removeTakeover() {
        takeoverView?.let { view -> runCatching { windowManager.removeView(view) } }
        takeoverOwner?.destroy()
        takeoverView = null
        takeoverOwner = null
    }

    private fun islandParams(topOffsetPx: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        x = 0
        y = topOffsetPx
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        title = "IronLog workout island"
    }

    /**
     * The island sits BELOW the status bar / camera (owner choice), centred on screen. Returns the geometry and the
     * window's top offset in px. The cutout bottom is respected too, for phones whose camera dips below the bar.
     */
    private fun islandGeometry(): Pair<IslandGeometry, Int> {
        val density = context.resources.displayMetrics.density
        var statusBarPx = 0
        var cutoutBottomPx = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = windowManager.currentWindowMetrics.windowInsets
            statusBarPx = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
            cutoutBottomPx = insets.displayCutout?.boundingRectTop?.takeIf { !it.isEmpty }?.bottom ?: 0
        }
        if (statusBarPx <= 0) {
            val rootInsets = islandView?.let { androidx.core.view.ViewCompat.getRootWindowInsets(it) }
            val bars = androidx.core.view.WindowInsetsCompat.Type.statusBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            statusBarPx = rootInsets?.getInsetsIgnoringVisibility(bars)?.top?.takeIf { it > 0 }
                ?: (28 * density).toInt()
        }
        val topDp = islandTopOffsetDp(statusBarPx / density, cutoutBottomPx / density)
        val screenWidthDp = context.resources.displayMetrics.widthPixels / density
        val geometry = IslandGeometry(
            compactHeight = ISLAND_COMPACT_HEIGHT_DP.dp,
            expandedHeight = ISLAND_EXPANDED_HEIGHT_DP.dp,
            expandedWidth = islandExpandedWidthDp(screenWidthDp).dp,
        )
        return geometry to (topDp * density).toInt()
    }
    private fun interactiveAndUnlocked(): Boolean {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return (power?.isInteractive ?: false) && !(keyguard?.isKeyguardLocked ?: true)
    }

    private fun inCall(): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION ||
            audio.mode == AudioManager.MODE_RINGTONE
    }

    private fun appInForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    companion object {
        const val TAKEOVER_AUTO_CLOSE_SECONDS = 45
    }
}

/** Window top: just under whichever is lower, the status bar or the camera cutout, plus a small gap. */
internal fun islandTopOffsetDp(statusBarDp: Float, cutoutBottomDp: Float): Float =
    maxOf(statusBarDp, cutoutBottomDp, 24f) + 6f

internal const val ISLAND_COMPACT_HEIGHT_DP = 34f
internal const val ISLAND_EXPANDED_HEIGHT_DP = 68f
