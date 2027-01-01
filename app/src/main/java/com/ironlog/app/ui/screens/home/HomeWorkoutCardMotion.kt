package com.ironlog.app.ui.screens.home

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalContext
import com.ironlog.app.services.ActiveWorkoutLive
import com.ironlog.app.services.RestLengthTracker
import com.ironlog.app.services.WorkoutTimerClock
import com.ironlog.app.services.compactClock
import com.ironlog.app.ui.screens.workout.restDrainFraction
import com.ironlog.app.ui.screens.workout.restFinalCueDue
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the Home card perimeter should draw right now. Read inside draw lambdas so ticks only redraw. */
internal class HomeCardPerimeterState {
    val progress = Animatable(0f)
    val cue = Animatable(0f)
    val ripple = Animatable(0f)
    var resting by mutableStateOf(false)
    var restFraction by mutableFloatStateOf(0f)
    var restText by mutableStateOf<String?>(null)
    var restPausedText by mutableStateOf<String?>(null)

    fun fraction(): Float = if (resting) restFraction else progress.value
}

@Composable
internal fun rememberHomeCardPerimeter(live: ActiveWorkoutLive, motionAllowed: Boolean, border: Boolean, pulse: Boolean): HomeCardPerimeterState {
    val context = LocalContext.current
    val state = remember { HomeCardPerimeterState() }
    val tracker = remember { RestLengthTracker() }
    // Saved across leaving Home for the workout screen, so returning animates only the NEW progress, once.
    var lastSeenDone by rememberSaveable(live.workoutId) { mutableIntStateOf(-1) }
    var lastSeenFraction by rememberSaveable(live.workoutId) { mutableFloatStateOf(-1f) }

    LaunchedEffect(live.workoutId, live.progress, motionAllowed, pulse) {
        state.ripple.snapTo(0f)
        val target = live.progress.fraction
        val firstSight = lastSeenDone < 0
        if (firstSight || !motionAllowed) {
            state.progress.snapTo(target)
        } else {
            state.progress.snapTo(lastSeenFraction.coerceIn(0f, 1f))
            if (pulse && live.progress.done > lastSeenDone) {
                launch {
                    state.ripple.snapTo(0f)
                    state.ripple.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
                    state.ripple.snapTo(0f)
                }
            }
            state.progress.animateTo(target, tween(900, easing = FastOutSlowInEasing))
        }
        lastSeenDone = live.progress.done
        lastSeenFraction = target
    }

    // Rest clock: per frame for a smooth drain when motion is allowed, once a second otherwise; idle when not resting.
    var previousRemaining by remember(live.restRevision) { mutableLongStateOf(Long.MAX_VALUE) }
    LaunchedEffect(live.restDeadline, live.restRevision, live.restPausedRemainingMs, motionAllowed, border) {
        state.restPausedText = if (live.restPaused) "Rest paused ${compactClock(live.restPausedRemainingMs)}" else null
        while (true) {
            val now = WorkoutTimerClock.now(context)
            val remaining = live.restRemainingMs(now)
            if (remaining <= 0L) {
                state.resting = false
                state.restText = null
                break
            }
            val total = tracker.totalFor(live.restRevision, live.restDeadline?.wallEndMs ?: 0L, remaining)
            state.resting = true
            state.restFraction = restDrainFraction(remaining, total)
            state.restText = "Rest ${compactClock(remaining)}"
            if (restFinalCueDue(previousRemaining, remaining) && motionAllowed && border) {
                launch {
                    state.cue.animateTo(1f, tween(260, easing = LinearEasing))
                    state.cue.animateTo(0f, tween(520, easing = FastOutSlowInEasing))
                }
            }
            previousRemaining = remaining
            if (motionAllowed && border) withFrameMillis { } else delay(1_000L - (remaining % 1_000L).coerceIn(0L, 999L) + 5L)
        }
    }
    return state
}

/** Eyebrow swap between TODAY'S WORKOUT and IN PROGRESS: rise in, fall away. Instant when motion is off. */
internal fun homeCardStateTransition(motion: Boolean): androidx.compose.animation.ContentTransform =
    if (!motion) {
        androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
    } else {
        (androidx.compose.animation.fadeIn(tween(220, delayMillis = 90)) +
            androidx.compose.animation.slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it / 2 }) togetherWith
            (androidx.compose.animation.fadeOut(tween(90)) +
                androidx.compose.animation.slideOutVertically(tween(220)) { -it / 2 })
    }

/** Start morph: the play glyph pops out larger while the active glyph springs in from small. */
internal fun homeCardIconMorph(motion: Boolean): androidx.compose.animation.ContentTransform =
    if (!motion) {
        androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
    } else {
        (androidx.compose.animation.fadeIn(tween(200, delayMillis = 80)) +
            androidx.compose.animation.scaleIn(
                androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
                initialScale = 0.3f,
            )) togetherWith
            (androidx.compose.animation.fadeOut(tween(120)) + androidx.compose.animation.scaleOut(tween(160), targetScale = 1.6f))
    }