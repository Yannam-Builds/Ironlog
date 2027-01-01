package com.ironlog.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ironlog.app.services.ActiveWorkoutLive
import com.ironlog.app.services.RestLengthTracker
import com.ironlog.app.services.WorkoutTimerClock
import com.ironlog.app.services.WorkoutTimerDeadline
import com.ironlog.app.services.island.IslandGeometry
import com.ironlog.app.services.island.IslandMode
import com.ironlog.app.services.island.WorkoutIsland
import com.ironlog.app.services.island.WorkoutMotionSettings
import com.ironlog.app.ui.components.rememberWorkoutMotionAllowed
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.screens.workout.WorkoutSetProgress
import androidx.compose.ui.text.style.TextAlign
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.delay

/** Uses the real pill with local preview state. No workout, service or overlay permission. */
@Composable
internal fun WorkoutIslandPreview(settings: WorkoutMotionSettings, balancedRendering: Boolean) {
    val context = LocalContext.current
    val color = useTheme().accent
    val motion = rememberWorkoutMotionAllowed(balancedRendering)
    val tracker = remember { RestLengthTracker() }
    var deadline by remember { mutableStateOf<WorkoutTimerDeadline?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val startedAt = remember { WorkoutTimerClock.now(context).wallTimeMs - 185_000L }

    fun startRest(milliseconds: Long) {
        val now = WorkoutTimerClock.now(context)
        expanded = false
        deadline = WorkoutTimerDeadline(now.wallTimeMs + milliseconds, now.elapsedRealtimeMs + milliseconds, now.bootCount)
    }

    fun endRest() {
        deadline = null
        expanded = true
    }

    LaunchedEffect(deadline) {
        val current = deadline ?: return@LaunchedEffect
        delay(current.remainingMs(WorkoutTimerClock.now(context)).coerceAtLeast(0L))
        endRest()
    }
    LaunchedEffect(expanded) {
        if (expanded) {
            delay(8_000L)
            expanded = false
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().heightIn(min = 84.dp),
            contentAlignment = Alignment.Center,
        ) {
            WorkoutIsland(
                live = ActiveWorkoutLive(
                    startWallMs = startedAt, dayName = "Preview", setLabel = "Set 3",
                    progress = WorkoutSetProgress(5, 18), restDeadline = deadline,
                    restRevision = deadline?.wallEndMs?.toString().orEmpty(),
                ),
                mode = if (expanded) IslandMode.REST_DONE else IslandMode.COMPACT,
                accent = color,
                geometry = IslandGeometry(34.dp, 68.dp, maxWidth.coerceAtMost(410.dp)),
                motion = motion,
                motionSettings = settings,
                restTracker = tracker,
                onOpen = { expanded = false },
                onDismiss = { expanded = false },
                onExtendRest = {
                    val now = WorkoutTimerClock.now(context)
                    startRest((deadline?.remainingMs(now) ?: 0L).coerceAtLeast(0L) + 30_000L)
                },
                onSkipRest = { deadline = null },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { startRest(15_000L) }, modifier = Modifier.weight(1f)) {
                Text("Try rest", textAlign = TextAlign.Center)
            }
            OutlinedButton(onClick = { if (expanded) expanded = false else endRest() }, modifier = Modifier.weight(1f)) {
                Text(if (expanded) "Collapse" else "Try rest over", textAlign = TextAlign.Center)
            }
        }
    }
}
