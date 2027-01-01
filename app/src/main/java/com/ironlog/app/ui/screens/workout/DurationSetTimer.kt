package com.ironlog.app.ui.screens.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ironlog.app.services.WorkoutTimerClock
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.util.formatDurationShort
import kotlinx.coroutines.delay

/** A stopwatch fills the duration draft; using it never marks a set performed. */
@Composable
internal fun DurationSetTimer(rowKey: String, onSeconds: (String) -> Unit) {
    val context = LocalContext.current
    val c = useTheme()
    val owner = LocalLifecycleOwner.current
    var startedWall by rememberSaveable(rowKey) { mutableLongStateOf(0L) }
    var startedElapsed by rememberSaveable(rowKey) { mutableLongStateOf(0L) }
    var startedBoot by rememberSaveable(rowKey) { mutableIntStateOf(-1) }
    var accumulated by rememberSaveable(rowKey) { mutableLongStateOf(0L) }
    fun elapsed(): Long = accumulated + if (startedWall <= 0) 0L else WorkoutTimerClock.elapsedSinceStartMs(
        startedWall, startedElapsed, startedBoot, WorkoutTimerClock.now(context),
    )
    var displayed by remember(rowKey) { mutableLongStateOf(elapsed()) }
    LaunchedEffect(startedWall, accumulated, rowKey, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                displayed = elapsed()
                if (startedWall <= 0) break
                delay(1000)
            } while (true)
        }
    }
    Column {
        Text("Set timer · ${formatDurationShort(displayed / 1000L)}", color = c.subtext)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = {
                if (startedWall > 0) {
                    accumulated = elapsed(); startedWall = 0L
                } else {
                    val now = WorkoutTimerClock.now(context)
                    startedWall = now.wallTimeMs; startedElapsed = now.elapsedRealtimeMs; startedBoot = now.bootCount
                }
            }) { Text(if (startedWall > 0) "Pause" else if (accumulated > 0) "Resume" else "Start timer") }
            TextButton(enabled = displayed > 0, onClick = {
                accumulated = elapsed(); startedWall = 0L
                onSeconds(((accumulated + 999L) / 1000L).coerceAtLeast(1).toString())
            }) { Text("Use seconds") }
            TextButton(enabled = displayed > 0, onClick = { accumulated = 0L; startedWall = 0L; displayed = 0L }) { Text("Reset") }
        }
    }
}
