package com.ironlog.app.ui.screens.settings

import androidx.core.net.toUri
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.services.island.WorkoutIslandPrefs
import com.ironlog.app.services.island.IslandTransition
import com.ironlog.app.services.island.WorkoutEffect
import com.ironlog.app.services.island.WorkoutMotionSettings
import com.ironlog.app.ui.components.IronLogSwitch
import com.ironlog.app.ui.context.useTheme
import androidx.compose.ui.text.style.TextAlign
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.theme.appPadding
import com.ironlog.app.ui.theme.appSpacedBy

/**
 * Workout island: a small pill over every app while a strength workout runs, plus an optional full-screen
 * "rest over" takeover. Turning the island on asks for Android's "Display over other apps" only at that moment.
 */
@Composable
fun WorkoutIslandSettingsCard(balancedRendering: Boolean = true) {
    val context = LocalContext.current
    val c = useTheme()
    val settings by WorkoutIslandPrefs.settings(context).collectAsStateWithLifecycle()
    var overlayGranted by remember { mutableStateOf(WorkoutIslandPrefs.canDrawOverlays(context)) }
    var awaitingGrant by rememberSaveable { mutableStateOf(false) }

    // Coming back from the system permission screen: finish the switch-on only if the user actually granted it.
    LifecycleResumeEffect(Unit) {
        overlayGranted = WorkoutIslandPrefs.canDrawOverlays(context)
        if (awaitingGrant) {
            awaitingGrant = false
            if (overlayGranted) WorkoutIslandPrefs.setIslandEnabled(context, true)
        }
        onPauseOrDispose { }
    }

    fun setIsland(enabled: Boolean) {
        if (!enabled) {
            WorkoutIslandPrefs.setIslandEnabled(context, false)
            return
        }
        if (WorkoutIslandPrefs.canDrawOverlays(context)) {
            WorkoutIslandPrefs.setIslandEnabled(context, true)
        } else {
            awaitingGrant = true
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure { awaitingGrant = false }
        }
    }

    val islandOn = settings.islandEnabled && overlayGranted
    Column(Modifier.fillMaxWidth(), verticalArrangement = appSpacedBy(4.dp)) {
        Text("Workout island", color = c.muted, style = MaterialTheme.typography.labelMedium)
        IslandToggleRow(
            title = "Show workout island",
            body = if (settings.islandEnabled && !overlayGranted) {
                "Needs \"Display over other apps\". Turn it on again to grant it."
            } else {
                "A small pill by the camera over any app while you train: workout time, rest countdown and set progress."
            },
            checked = islandOn,
            enabled = true,
            onChange = ::setIsland,
        )
        IslandToggleRow(
            title = "Full-screen rest alert",
            body = "When rest ends, cover the screen with a \"Rest over\" card. Dismiss in one tap; closes itself " +
                "after ${com.ironlog.app.services.island.WorkoutIslandController.TAKEOVER_AUTO_CLOSE_SECONDS} s. " +
                "Never during calls, on the lock screen or over IronLog itself.",
            checked = settings.restTakeoverEnabled && islandOn,
            enabled = islandOn,
            onChange = { WorkoutIslandPrefs.setRestTakeoverEnabled(context, it) },
        )
        var showAnimations by rememberSaveable { mutableStateOf(false) }
        OutlinedButton(onClick = { showAnimations = !showAnimations }) {
            Text(if (showAnimations) "Hide island animations" else "Island animations", textAlign = TextAlign.Center)
        }
        if (showAnimations) SettingsOptionGroup(separated = false) {
            var chooseStyle by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { chooseStyle = true }) {
                    Text("Pill transition · ${settings.motion.transition.label}", textAlign = TextAlign.Center)
                }
                DropdownMenu(expanded = chooseStyle, onDismissRequest = { chooseStyle = false }) {
                    IslandTransition.entries.forEach { style ->
                        DropdownMenuItem(text = { Text(style.label) }, onClick = {
                            WorkoutIslandPrefs.setTransition(context, style)
                            chooseStyle = false
                        })
                    }
                }
            }
            MotionToggle(settings.motion, WorkoutEffect.ISLAND_WAVE, "Animated wave", "Moves while progress is visible.")
            MotionToggle(settings.motion, WorkoutEffect.ISLAND_ICONS, "Animated icons", "Animates state changes and rings once in the final seconds of rest.")
            MotionToggle(settings.motion, WorkoutEffect.ISLAND_REST_SWIPE, "Rest swipe shortcuts", "During a countdown, swipe right to add 30 seconds or left to skip the rest.")
            WorkoutIslandPreview(settings.motion, balancedRendering)
        }
    }
}

@Composable
internal fun HomeWorkoutMotionSettingsCard() {
    val context = LocalContext.current
    val c = useTheme()
    val settings by WorkoutIslandPrefs.settings(context).collectAsStateWithLifecycle()
    var showAnimations by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { showAnimations = !showAnimations }, modifier = Modifier.fillMaxWidth()) {
        Text(if (showAnimations) "Hide Home card animations" else "Home card animations", textAlign = TextAlign.Center)
    }
    if (showAnimations) {
        SettingsOptionGroup {
            Text("Before a workout", color = c.muted, style = MaterialTheme.typography.labelMedium)
            MotionToggle(settings.motion, WorkoutEffect.IDLE_SHINE, "Card shine", "A slow light sweep that also responds to tilt.")
            MotionToggle(settings.motion, WorkoutEffect.IDLE_PRESS, "Press depth", "Gently compresses the card and its controls on touch.")
            MotionToggle(settings.motion, WorkoutEffect.IDLE_GLINT, "Touch glint", "Shows a brief reflection when you press Start.")
        }
        SettingsOptionGroup {
            Text("During a workout", color = c.muted, style = MaterialTheme.typography.labelMedium)
            MotionToggle(settings.motion, WorkoutEffect.ACTIVE_SHINE, "Card shine", "Light follows the phone as you tilt it.")
            MotionToggle(settings.motion, WorkoutEffect.ACTIVE_PRESS, "Press depth", "Gently compresses the card and its controls on touch.")
            MotionToggle(settings.motion, WorkoutEffect.ACTIVE_TRANSITION, "Start and finish transition", "Animates the title, icon, and card size.")
            MotionToggle(settings.motion, WorkoutEffect.ACTIVE_BORDER, "Progress and rest border", "Fills with sets and drains during rest.")
            MotionToggle(settings.motion, WorkoutEffect.ACTIVE_PULSE, "Saved-set pulse", "Shows one pulse when you return to new set progress.")
            MotionToggle(settings.motion, WorkoutEffect.ACTIVE_FILL, "Progress fill", "Adds a subtle gradient as planned sets are completed.")
        }
    }
}

@Composable
private fun MotionToggle(settings: WorkoutMotionSettings, effect: WorkoutEffect, title: String, body: String) {
    val context = LocalContext.current
    IslandToggleRow(title, body, effect in settings, enabled = true, onChange = {
        WorkoutIslandPrefs.setEffect(context, effect, it)
    })
}

@Composable
private fun IslandToggleRow(title: String, body: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val c = useTheme()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .appPadding(vertical = settingsOptionPadding),
        horizontalArrangement = appSpacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = appSpacedBy(4.dp)) {
            Text(title, color = if (enabled) c.text else c.muted, style = MaterialTheme.typography.titleSmall)
            Text(body, color = c.subtext, style = MaterialTheme.typography.bodySmall)
        }
        IronLogSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
