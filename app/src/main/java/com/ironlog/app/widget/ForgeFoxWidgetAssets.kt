package com.ironlog.app.widget

import androidx.annotation.DrawableRes
import com.ironlog.app.R

object ForgeFoxWidgetAssets {
    @DrawableRes
    val streakIcon: Int = R.drawable.ic_forge_streak_dumbbell

    @DrawableRes
    fun mascotFor(state: WidgetVisualState): Int = when (state) {
        WidgetVisualState.ACTIVE_STREAK -> R.drawable.forgefox_widget_active
        WidgetVisualState.AT_RISK -> R.drawable.forgefox_widget_at_risk
        WidgetVisualState.WORKOUT_SOON -> R.drawable.forgefox_widget_workout_soon
        WidgetVisualState.WORKOUT_DONE -> R.drawable.forgefox_widget_done
        WidgetVisualState.RECOVERY_DAY -> R.drawable.forgefox_widget_recovery
        WidgetVisualState.EARLY_WORKOUT -> R.drawable.forgefox_widget_early_workout
        WidgetVisualState.NO_EXCUSES -> R.drawable.forgefox_widget_coach
        WidgetVisualState.NEW_PB -> R.drawable.forgefox_widget_pb
        WidgetVisualState.COMEBACK -> R.drawable.forgefox_widget_comeback
        WidgetVisualState.MISSION_COMPLETE -> R.drawable.forgefox_widget_mission_complete
    }
    @DrawableRes
    internal fun trainingPoseFor(state: WidgetVisualState): Int = when (state) {
        WidgetVisualState.ACTIVE_STREAK -> R.drawable.forgefox_22_dumbbell
        WidgetVisualState.AT_RISK -> R.drawable.forgefox_27_repair_streak
        WidgetVisualState.WORKOUT_SOON -> R.drawable.forgefox_29_checking_watch
        WidgetVisualState.WORKOUT_DONE -> R.drawable.forgefox_24_tired_towel
        WidgetVisualState.RECOVERY_DAY -> R.drawable.forgefox_28_rest_blanket
        WidgetVisualState.EARLY_WORKOUT -> R.drawable.forgefox_07_determined
        WidgetVisualState.NO_EXCUSES -> R.drawable.forgefox_30_coach_arms_crossed
        WidgetVisualState.NEW_PB -> R.drawable.forgefox_25_trophy_medal
        WidgetVisualState.COMEBACK -> R.drawable.forgefox_18_fist_pump
        WidgetVisualState.MISSION_COMPLETE -> R.drawable.forgefox_32_level_up
    }

    @DrawableRes
    internal fun artworkFor(state: WidgetVisualState, appearance: WidgetAppearance): Int? = when (appearance) {
        WidgetAppearance.CLASSIC -> mascotFor(state)
        WidgetAppearance.TRAINING -> trainingPoseFor(state)
        WidgetAppearance.DATA_ONLY -> null
    }
}
