package com.ironlog.app.services.island

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class IslandTransition(val label: String) {
    GRAVITY("Gravity"), SPRING("Spring"), FADE("Fade"), INSTANT("Instant"),
}

enum class WorkoutEffect(val defaultEnabled: Boolean = true) {
    ISLAND_WAVE, ISLAND_ICONS, ISLAND_REST_SWIPE(false),
    IDLE_SHINE, IDLE_PRESS(false), IDLE_GLINT(false),
    ACTIVE_SHINE, ACTIVE_PRESS, ACTIVE_TRANSITION, ACTIVE_BORDER, ACTIVE_PULSE, ACTIVE_FILL,
}

/**
 * Workout island preferences. Device-local SharedPreferences (like card shine), so no database schema change.
 * Both default OFF: the island needs "Display over other apps", which the user grants deliberately.
 */
data class WorkoutIslandSettings(
    val islandEnabled: Boolean = false,
    val restTakeoverEnabled: Boolean = false,
    val motion: WorkoutMotionSettings = WorkoutMotionSettings(),
)

data class WorkoutMotionSettings(
    val transition: IslandTransition = IslandTransition.SPRING,
    val effects: Set<WorkoutEffect> = WorkoutEffect.entries.filter { it.defaultEnabled }.toSet(),
) {
    operator fun contains(effect: WorkoutEffect) = effect in effects
}

object WorkoutIslandPrefs {
    private const val FILE = "ironlog_workout_island"
    private const val KEY_ISLAND = "island_enabled"
    private const val KEY_TAKEOVER = "rest_takeover_enabled"

    @Volatile private var flow: MutableStateFlow<WorkoutIslandSettings>? = null

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun settings(context: Context): StateFlow<WorkoutIslandSettings> {
        flow?.let { return it.asStateFlow() }
        return synchronized(this) {
            flow ?: MutableStateFlow(read(context)).also { flow = it }
        }.asStateFlow()
    }

    fun current(context: Context): WorkoutIslandSettings = settings(context).value

    private fun read(context: Context): WorkoutIslandSettings {
        val p = prefs(context)
        return WorkoutIslandSettings(
            islandEnabled = p.getBoolean(KEY_ISLAND, false),
            restTakeoverEnabled = p.getBoolean(KEY_TAKEOVER, false),
            motion = WorkoutMotionSettings(
                transition = IslandTransition.entries.firstOrNull { it.name == p.getString("transition", null) }
                    ?: IslandTransition.SPRING,
                effects = WorkoutEffect.entries.filter { p.getBoolean(effectKey(it), it.defaultEnabled) }.toSet(),
            ),
        )
    }

    fun setIslandEnabled(context: Context, enabled: Boolean) = write(context) { it.copy(islandEnabled = enabled) }

    fun setRestTakeoverEnabled(context: Context, enabled: Boolean) = write(context) { it.copy(restTakeoverEnabled = enabled) }

    internal fun setTransition(context: Context, transition: IslandTransition) = write(context) {
        it.copy(motion = it.motion.copy(transition = transition))
    }

    internal fun setEffect(context: Context, effect: WorkoutEffect, enabled: Boolean) = write(context) {
        val effects = if (enabled) it.motion.effects + effect else it.motion.effects - effect
        it.copy(motion = it.motion.copy(effects = effects))
    }

    private fun effectKey(effect: WorkoutEffect) = "motion_${effect.name.lowercase(java.util.Locale.ROOT)}"

    @Synchronized
    private fun write(context: Context, change: (WorkoutIslandSettings) -> WorkoutIslandSettings) {
        val next = change(current(context))
        prefs(context).edit {
            putBoolean(KEY_ISLAND, next.islandEnabled)
            putBoolean(KEY_TAKEOVER, next.restTakeoverEnabled)
            putString("transition", next.motion.transition.name)
            WorkoutEffect.entries.forEach { putBoolean(effectKey(it), it in next.motion) }
        }
        (flow ?: MutableStateFlow(next).also { flow = it }).value = next
    }

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)
}

/** The island runs only when the user turned it on AND Android still grants the overlay permission. */
internal fun workoutIslandShouldShow(settings: WorkoutIslandSettings, overlayGranted: Boolean): Boolean =
    settings.islandEnabled && overlayGranted

/**
 * Full-screen rest takeover is a strong interruption, so it is skipped whenever it would be unsafe or pointless:
 * not enabled, island off, phone locked or screen off (overlays cannot show there), a call in progress, or
 * IronLog already in the foreground (the workout screen shows rest completion itself).
 */
internal fun restTakeoverAllowed(
    settings: WorkoutIslandSettings,
    overlayGranted: Boolean,
    interactiveAndUnlocked: Boolean,
    inCall: Boolean,
    appInForeground: Boolean,
): Boolean = settings.restTakeoverEnabled && workoutIslandShouldShow(settings, overlayGranted) &&
    interactiveAndUnlocked && !inCall && !appInForeground
