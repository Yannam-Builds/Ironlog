package com.ironlog.app.ui.screens.workout

import androidx.compose.runtime.mutableIntStateOf
import com.ironlog.app.ui.theme.appSpacedBy
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.Color
import com.ironlog.app.ui.theme.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.services.WorkoutClockSnapshot
import com.ironlog.app.services.WorkoutTimerClock
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.state.WorkoutAction
import com.ironlog.app.ui.theme.IronLogType
import com.ironlog.app.ui.theme.IronLogThemeTokens
import com.ironlog.app.util.formatDurationShort
import com.ironlog.app.util.HapticsEngine
import kotlinx.coroutines.delay

@Composable
internal fun RestTimerPanel(
    restTimer: com.ironlog.app.ui.state.RestTimerState,
    modifier: Modifier,
    dispatch: (WorkoutAction) -> Unit,
    controlsEnabled: Boolean,
    hapticFeedback: Boolean,
    contextLabel: String? = null,
) {
    val c = useTheme()
    val context = LocalContext.current
    if (!showRestControls(restTimer)) return
    val currentBootCount = remember { WorkoutTimerClock.now(context).bootCount }
    fun remainingMs(): Long {
        if (restTimer.paused) return restTimer.pausedRemainingMs?.coerceAtLeast(0L) ?: 0L
        return com.ironlog.app.services.WorkoutTimerDeadline(
            wallEndMs = restTimer.endTime ?: 0L,
            elapsedEndMs = restTimer.endElapsedTime ?: 0L,
            bootCount = restTimer.bootCount,
        ).remainingMs(WorkoutClockSnapshot(
            wallTimeMs = System.currentTimeMillis(),
            elapsedRealtimeMs = SystemClock.elapsedRealtime(),
            bootCount = currentBootCount,
        )).coerceAtLeast(0L)
    }
    var remaining by remember(
        restTimer.endTime,
        restTimer.endElapsedTime,
        restTimer.bootCount,
        restTimer.paused,
        restTimer.pausedRemainingMs,
    ) {
        mutableIntStateOf(((remainingMs() + 999L) / 1_000L).toInt())
    }
    LaunchedEffect(
        restTimer.endTime,
        restTimer.endElapsedTime,
        restTimer.bootCount,
        restTimer.paused,
        restTimer.pausedRemainingMs,
    ) {
        while (restTimer.active && !restTimer.paused) {
            remaining = ((remainingMs() + 999L) / 1_000L).toInt()
            if (remaining <= 0) {
                // Do not cancel or rewrite the deadline here. The service posts exactly one
                // completion alert, then compare-and-clears the persisted deadline.
                dispatch(WorkoutAction.RestExpired)
                break
            }
            delay(500)
        }
    }
    WorkoutRestControls(
        timeLabel = formatDurationShort(remaining), paused = restTimer.paused,
        enabled = controlsEnabled, contextLabel = contextLabel, modifier = modifier,
        onAdd = {
            if (hapticFeedback) HapticsEngine.selection(context)
            dispatch(WorkoutAction.Add30s)
        },
        onToggle = {
                    if (hapticFeedback) HapticsEngine.lightConfirm(context)
                    if (restTimer.paused) {
                        val now = WorkoutClockSnapshot(
                            wallTimeMs = System.currentTimeMillis(),
                            elapsedRealtimeMs = SystemClock.elapsedRealtime(),
                            bootCount = currentBootCount,
                        )
                        val deadline = WorkoutTimerClock.deadlineAfter(
                            now,
                            restTimer.pausedRemainingMs?.coerceAtLeast(0L) ?: 0L,
                        )
                        dispatch(WorkoutAction.ResumeRest(
                            newEndTime = deadline.wallEndMs,
                            newEndElapsedTime = deadline.elapsedEndMs,
                            bootCount = deadline.bootCount,
                        ))
                    } else {
                        dispatch(WorkoutAction.PauseRest(
                            pausedAt = System.currentTimeMillis(),
                            remainingMs = remainingMs(),
                        ))
                    }
        },
        onSkip = {
            if (hapticFeedback) HapticsEngine.mediumStrong(context)
            dispatch(WorkoutAction.SkipRest)
        },
    )
}

@Composable
private fun RollingTimerText(
    value: String,
    color: Color,
    fontWeight: FontWeight,
    fontSizeSp: Int,
) {
    Row(horizontalArrangement = appSpacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
        value.forEachIndexed { idx, ch ->
            AnimatedContent(
                targetState = ch,
                transitionSpec = {
                    slideInVertically { full -> full } togetherWith slideOutVertically { full -> -full }
                },
                label = "timer_digit_$idx",
            ) { animated ->
                Text(
                    animated.toString(),
                    color = color,
                    fontWeight = fontWeight,
                    fontSize = fontSizeSp.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun ActiveWorkoutRollingTimerText(vm: ActiveWorkoutViewModel, c: IronLogThemeTokens) {
    val elapsedSeconds by vm.elapsedSeconds.collectAsStateWithLifecycle()
    RollingTimerText(
        value = formatDurationShort(elapsedSeconds),
        color = c.accent,
        fontWeight = FontWeight.Bold,
        fontSizeSp = IronLogType.body.fontSize,
    )
}
