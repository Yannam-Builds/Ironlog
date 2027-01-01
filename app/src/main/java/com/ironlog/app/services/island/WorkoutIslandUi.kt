package com.ironlog.app.services.island

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.services.ActiveWorkoutLive
import com.ironlog.app.services.RestLengthTracker
import com.ironlog.app.services.WorkoutClockSnapshot
import com.ironlog.app.services.WorkoutTimerClock
import com.ironlog.app.services.compactClock
import com.ironlog.app.services.elapsedClock
import com.ironlog.app.ui.screens.workout.REST_FINAL_CUE_MS
import com.ironlog.app.ui.screens.workout.restDrainFraction
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** The island is always a pill. It only grows (still a pill) when a rest runs out. */
internal enum class IslandMode { COMPACT, REST_DONE }

/** What the leading icon says about the session right now. */
internal enum class IslandGlyph { NOT_STARTED, LIFTING, RESTING, REST_ENDING, REST_PAUSED, REST_DONE, ALL_SETS_DONE }

private val IslandBlack = Color(0xFF000000)
private val IslandText = Color(0xFFF4F4F6)
private val IslandMuted = Color(0xFF9C9CA6)
private val IslandRest = Color(0xFF34C77B)
private val IslandWarn = Color(0xFFFFB547)

private fun <T> islandSpring() = spring<T>(dampingRatio = 0.8f, stiffness = 420f)

/** One-second clock aligned to the next whole second, so digits change together. */
@Composable
private fun rememberIslandClock(): WorkoutClockSnapshot {
    val context = LocalContext.current
    var now by remember { mutableStateOf(WorkoutTimerClock.now(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            now = WorkoutTimerClock.now(context)
            delay(1_000L - (now.wallTimeMs % 1_000L) + 5L)
        }
    }
    return now
}

internal data class IslandGeometry(
    val compactHeight: Dp,
    val expandedHeight: Dp,
    val expandedWidth: Dp,
)

/** Everything the pill shows, derived once per tick from session state. */
internal data class IslandFace(
    val glyph: IslandGlyph,
    val resting: Boolean,
    val barFraction: Float,
    val timeText: String,
    val statusText: String,
    val title: String,
)

/** Pure icon choice, so every live state has a recognisable glyph. Rest states win over set progress. */
internal fun islandGlyph(live: ActiveWorkoutLive, restRemainingMs: Long, restDone: Boolean): IslandGlyph = when {
    restDone -> IslandGlyph.REST_DONE
    restRemainingMs in 1..REST_FINAL_CUE_MS -> IslandGlyph.REST_ENDING
    restRemainingMs > 0L -> IslandGlyph.RESTING
    live.restPaused -> IslandGlyph.REST_PAUSED
    live.progress.planned > 0 && live.progress.done >= live.progress.planned -> IslandGlyph.ALL_SETS_DONE
    live.progress.done == 0 && live.startWallMs <= 0L -> IslandGlyph.NOT_STARTED
    else -> IslandGlyph.LIFTING
}

internal fun islandFace(
    live: ActiveWorkoutLive,
    now: WorkoutClockSnapshot,
    tracker: RestLengthTracker,
    restDone: Boolean = false,
): IslandFace {
    val remaining = live.restRemainingMs(now)
    val resting = remaining > 0L
    val total = if (resting) tracker.totalFor(live.restRevision, live.restDeadline?.wallEndMs ?: 0L, remaining) else 0L
    val progress = live.progress.takeIf { it.planned > 0 }?.let { "${it.done} of ${it.planned} sets" }
    val setDone = live.setLabel.takeIf(String::isNotBlank)?.let { "$it done" }
    val status = when {
        restDone -> listOfNotNull(setDone, progress).joinToString(" · ").ifBlank { "Next set" }
        resting -> listOfNotNull("Rest", setDone, progress).joinToString(" · ")
        live.restPaused -> "Rest paused"
        else -> listOfNotNull(live.setLabel.takeIf(String::isNotBlank), progress).joinToString(" · ").ifBlank { "Training" }
    }
    return IslandFace(
        glyph = islandGlyph(live, remaining, restDone),
        resting = resting,
        barFraction = if (resting) restDrainFraction(remaining, total) else live.progress.fraction,
        timeText = when {
            resting -> compactClock(remaining)
            live.restPaused -> compactClock(live.restPausedRemainingMs)
            live.startWallMs > 0L -> elapsedClock(now.wallTimeMs - live.startWallMs)
            else -> "--:--"
        },
        statusText = status,
        title = if (restDone) "Rest over" else live.dayName ?: "Workout",
    )
}

private fun glyphIcon(glyph: IslandGlyph): ImageVector = when (glyph) {
    IslandGlyph.NOT_STARTED -> Icons.Outlined.PlayCircle
    IslandGlyph.LIFTING -> Icons.Outlined.FitnessCenter
    IslandGlyph.RESTING -> Icons.Outlined.Timer
    IslandGlyph.REST_ENDING -> Icons.Outlined.NotificationsActive
    IslandGlyph.REST_PAUSED -> Icons.Outlined.PauseCircle
    IslandGlyph.REST_DONE -> Icons.Outlined.CheckCircle
    IslandGlyph.ALL_SETS_DONE -> Icons.Outlined.EmojiEvents
}

private fun glyphColor(glyph: IslandGlyph, accent: Color): Color = when (glyph) {
    IslandGlyph.RESTING, IslandGlyph.REST_DONE -> IslandRest
    IslandGlyph.REST_ENDING, IslandGlyph.ALL_SETS_DONE -> IslandWarn
    IslandGlyph.REST_PAUSED -> IslandMuted
    else -> accent
}

private fun glyphLabel(glyph: IslandGlyph): String = when (glyph) {
    IslandGlyph.NOT_STARTED -> "Ready"
    IslandGlyph.LIFTING -> "Lifting"
    IslandGlyph.RESTING -> "Resting"
    IslandGlyph.REST_ENDING -> "Rest almost over"
    IslandGlyph.REST_PAUSED -> "Rest paused"
    IslandGlyph.REST_DONE -> "Rest over"
    IslandGlyph.ALL_SETS_DONE -> "All planned sets done"
}

@Composable
internal fun WorkoutIsland(
    live: ActiveWorkoutLive,
    mode: IslandMode,
    accent: Color,
    geometry: IslandGeometry,
    motion: Boolean,
    motionSettings: WorkoutMotionSettings,
    restTracker: RestLengthTracker,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onExtendRest: () -> Unit = {},
    onSkipRest: () -> Unit = {},
) {
    val now = rememberIslandClock()
    val restDone = mode == IslandMode.REST_DONE
    val compactFace = islandFace(live, now, restTracker)
    var expandedFace by remember { mutableStateOf<IslandFace?>(null) }
    val currentExpandedFace = if (restDone) islandFace(live, now, restTracker, restDone = true) else null
    if (currentExpandedFace != null) androidx.compose.runtime.SideEffect { expandedFace = currentExpandedFace }
    val view = LocalView.current
    var lastMode by remember { mutableStateOf(mode) }
    LaunchedEffect(mode) {
        if (motion && mode != lastMode) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        lastMode = mode
    }
    val scope = rememberCoroutineScope()
    val dragY = remember { Animatable(0f) }
    val dismiss by rememberUpdatedState(onDismiss)
    val extendRest by rememberUpdatedState(onExtendRest)
    val skipRest by rememberUpdatedState(onSkipRest)
    LaunchedEffect(restDone, motion) {
        if (!restDone || !motion) dragY.snapTo(0f)
    }
    val density = LocalDensity.current
    val collapsePx = with(density) { 28.dp.toPx() }
    val maxPullPx = with(density) { 70.dp.toPx() }
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val squeeze by animateFloatAsState(if (pressed && motion) 0.95f else 1f, islandSpring(), label = "pillSqueeze")
    val iconMotion = motion && WorkoutEffect.ISLAND_ICONS in motionSettings
    val waveMotion = motion && WorkoutEffect.ISLAND_WAVE in motionSettings
    val tint = glyphColor(compactFace.glyph, accent)
    val wave = rememberWavePhase(waveMotion && (compactFace.barFraction > 0f || restDone))
    val transitionStyle = if (motion) motionSettings.transition else IslandTransition.INSTANT
    val restShortcuts = !restDone && compactFace.resting && WorkoutEffect.ISLAND_REST_SWIPE in motionSettings
    val swipeThreshold = with(density) { 48.dp.toPx() }

    Box(
        Modifier
            .graphicsLayer { translationY = dragY.value; scaleX = squeeze; scaleY = squeeze }
            // Always a pill: radius is half of whatever the height is, in both states.
            .clip(RoundedCornerShape(percent = 50))
            .background(IslandBlack)
            .clickable(interactionSource = press, indication = null, onClick = if (restDone) onDismiss else onOpen)
            .then(if (restShortcuts) Modifier
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Add 30 seconds of rest") { extendRest(); true },
                        CustomAccessibilityAction("Skip rest") { skipRest(); true },
                    )
                }
                .pointerInput(live.restRevision, swipeThreshold) {
                    var distance = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { distance = 0f },
                        onDragEnd = {
                            when {
                                distance >= swipeThreshold -> extendRest()
                                distance <= -swipeThreshold -> skipRest()
                            }
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            distance += amount
                        },
                    )
                }
            else Modifier)
            .pointerInput(restDone, motion) {
                if (!restDone) return@pointerInput
                var pull = 0f
                detectVerticalDragGestures(
                    onDragStart = { pull = 0f },
                    onDragEnd = {
                        if (pull < -collapsePx) dismiss()
                        scope.launch { if (motion) dragY.animateTo(0f, islandSpring()) else dragY.snapTo(0f) }
                    },
                    onDragCancel = { scope.launch { if (motion) dragY.animateTo(0f, islandSpring()) else dragY.snapTo(0f) } },
                ) { _, delta ->
                    pull = (pull + if (delta < 0) delta else delta * 0.2f).coerceIn(-maxPullPx, maxPullPx * 0.2f)
                    val offset = pull
                    if (motion) scope.launch { dragY.snapTo(offset) }
                }
            },
    ) {
        AnimatedContent(
            targetState = restDone,
            transitionSpec = {
                when {
                    transitionStyle == IslandTransition.INSTANT ->
                        (EnterTransition.None togetherWith ExitTransition.None) using null
                    transitionStyle == IslandTransition.FADE ->
                        (fadeIn(tween(190)) togetherWith fadeOut(tween(140))) using
                            SizeTransform(clip = true) { _, _ -> tween(190) }
                    transitionStyle == IslandTransition.GRAVITY && !targetState ->
                        (fadeIn(tween(150, delayMillis = 160)) togetherWith
                            (scaleOut(tween(340, easing = FastOutSlowInEasing), targetScale = .09f,
                                transformOrigin = TransformOrigin(.5f, 0f)) +
                                slideOutVertically(tween(340, easing = FastOutSlowInEasing)) { -it / 4 } +
                                fadeOut(tween(160, delayMillis = 170)))) using
                            SizeTransform(clip = true) { _, _ -> tween(340, easing = FastOutSlowInEasing) }
                    else ->
                        (fadeIn(tween(200, delayMillis = 90)) + scaleIn(tween(260, delayMillis = 60), initialScale = .92f)) togetherWith
                            fadeOut(tween(100)) using SizeTransform(clip = true) { _, _ -> islandSpring() }
                }
            },
            contentAlignment = Alignment.TopCenter,
            label = "island",
        ) { expanded ->
            if (!expanded) {
                CompactPill(compactFace, tint, accent, geometry, wave, iconMotion, waveMotion)
            } else {
                val face = currentExpandedFace ?: expandedFace
                if (face != null) RestDonePill(face, geometry, wave, iconMotion, waveMotion, onOpen)
            }
        }
    }
}

@Composable
private fun CompactPill(face: IslandFace, tint: Color, accent: Color, geometry: IslandGeometry, wave: State<Float>, iconMotion: Boolean, waveMotion: Boolean) {
    Row(
        Modifier
            .height(geometry.compactHeight)
            .padding(start = 10.dp, end = 14.dp)
            .semantics { contentDescription = "IronLog: ${glyphLabel(face.glyph)}, ${face.timeText}. Tap to open the workout." },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StateGlyph(face.glyph, tint, Modifier.size(18.dp), iconMotion)
        WaveBar(
            fraction = face.barFraction,
            color = if (face.resting) tint else accent,
            phase = wave,
            motion = waveMotion,
            modifier = Modifier.width(64.dp).height(12.dp),
        )
        // The rest timer (or workout time between sets) is always on the pill.
        Text(face.timeText, color = if (face.resting) tint else IslandText, fontSize = 14.sp,
            fontWeight = FontWeight.Black, maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            // Fixed minimum width so the pill does not twitch as digits change every second.
            modifier = Modifier.widthIn(min = 44.dp))
    }
}

@Composable
private fun RestDonePill(face: IslandFace, geometry: IslandGeometry, wave: State<Float>, iconMotion: Boolean, waveMotion: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier
            .width(geometry.expandedWidth)
            .height(geometry.expandedHeight)
            .clip(RoundedCornerShape(percent = 50))
            .background(lerp(IslandBlack, IslandRest, .16f))
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(IslandRest.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            StateGlyph(IslandGlyph.REST_DONE, IslandRest, Modifier.size(24.dp), iconMotion)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(face.title, color = IslandText, fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 1,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Text(face.statusText, color = IslandRest, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            WaveBar(fraction = face.barFraction.coerceAtLeast(0.02f), color = IslandRest, phase = wave, motion = waveMotion,
                modifier = Modifier.fillMaxWidth().height(8.dp))
        }
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(IslandRest).clickable(onClick = onOpen)
                .semantics { contentDescription = "Back to workout" },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = Color.Black, modifier = Modifier.size(24.dp)) }
    }
}

/** Icon swaps with a small pop when the live state changes; rest-ending gently rings. */
@Composable
private fun StateGlyph(glyph: IslandGlyph, tint: Color, modifier: Modifier, motion: Boolean) {
    val ring = remember { Animatable(0f) }
    LaunchedEffect(motion, glyph) {
        ring.snapTo(0f)
        if (motion && glyph == IslandGlyph.REST_ENDING) {
            ring.animateTo(0f, keyframes {
                durationMillis = 520
                10f at 110
                -8f at 235
                4f at 365
            })
        }
    }
    AnimatedContent(
        targetState = glyph,
        transitionSpec = {
            if (!motion) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(160)) + scaleIn(islandSpring(), initialScale = 0.4f)) togetherWith
                (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 1.4f))
        },
        label = "glyph",
    ) { g ->
        Icon(glyphIcon(g), contentDescription = null, tint = tint, modifier = modifier.graphicsLayer { rotationZ = if (motion) ring.value else 0f })
    }
}

/** Shared phase for every wave on the island: one smooth cycle left→right every 2.4 s. */
@Composable
private fun rememberWavePhase(motion: Boolean): State<Float> {
    if (!motion) return remember { mutableFloatStateOf(0f) }
    val t = rememberInfiniteTransition(label = "wave")
    return t.animateFloat(0f, 1f, infiniteRepeatable(tween(2_400, easing = LinearEasing), RepeatMode.Restart), label = "wavePhase")
}

/**
 * Progress drawn as a flowing sine wave on the filled part and a faint flat line on the rest. The wave travels
 * left→right and its height slowly breathes; with motion off it is a calm static wave. Phase is read in draw only.
 */
@Composable
private fun WaveBar(fraction: Float, color: Color, phase: State<Float>, motion: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val mid = size.height / 2f
        val stroke = (size.height * 0.28f).coerceAtLeast(2f)
        val fillEnd = size.width * fraction.coerceIn(0f, 1f)
        // Track
        drawLine(color.copy(alpha = 0.22f), Offset(fillEnd, mid), Offset(size.width, mid), stroke, StrokeCap.Round)
        if (fillEnd < 1f) return@Canvas
        val p = phase.value
        val breath = if (motion) 0.6f + 0.4f * sin(2f * PI.toFloat() * p) else 0.8f
        val amplitude = (size.height / 2f - stroke / 2f) * breath
        val wavelength = size.height * 2.6f
        val path = Path()
        var x = 0f
        val step = 1.5f
        while (x <= fillEnd) {
            // Fade the wave to flat at both ends so it never pokes past the rounded caps.
            val edge = (minOf(x, fillEnd - x) / (wavelength * 0.5f)).coerceIn(0f, 1f)
            val y = mid + amplitude * edge * sin(2f * PI.toFloat() * (x / wavelength - p))
            if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
            x += step
        }
        drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round))
    }
}

/**
 * Full-screen "rest over" takeover. Always escapable: one tap to return to the workout, one to dismiss, and it
 * closes itself after [autoCloseSeconds]. Never shown during calls, on the lock screen, or over IronLog itself.
 */
@Composable
internal fun RestTakeover(
    live: ActiveWorkoutLive,
    accent: Color,
    autoCloseSeconds: Int,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    var left by remember { mutableIntStateOf(autoCloseSeconds) }
    LaunchedEffect(Unit) {
        while (left > 0) { delay(1_000L); left -= 1 }
        onDismiss()
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xF2050507)).clickable(enabled = false) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = IslandRest, modifier = Modifier.size(84.dp))
            Text("REST OVER", color = IslandRest, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Text(live.dayName ?: "Back to your workout", color = IslandText, fontSize = 30.sp, fontWeight = FontWeight.Black,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
            val detail = listOfNotNull(
                live.setLabel.takeIf(String::isNotBlank)?.let { "$it done" },
                live.progress.takeIf { it.planned > 0 }?.let { "${it.done} of ${it.planned} planned sets" },
            ).joinToString(" · ")
            if (detail.isNotBlank()) Text(detail, color = IslandMuted, fontSize = 15.sp)
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(accent)
                    .clickable(onClick = onOpen),
                contentAlignment = Alignment.Center,
            ) { Text("Back to workout", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black) }
            Box(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xFF1E1E24))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { Text("Dismiss", color = IslandText, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            Text("Closes in ${left}s", color = IslandMuted, fontSize = 12.sp)
        }
    }
}

/** Rest-over pill width: most of the screen in portrait, clamped so tablets and landscape stay a pill. */
internal fun islandExpandedWidthDp(screenWidthDp: Float): Float = (screenWidthDp * 0.9f).coerceIn(280f, 460f)
