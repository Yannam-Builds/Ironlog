package com.ironlog.app.util

import android.content.Context
import android.content.ContextWrapper
import android.app.Activity
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants

/** Direct vibration must honor the same system switch as view haptic feedback. */
internal fun systemHapticsEnabled(context: Context): Boolean = runCatching {
    Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
}.getOrDefault(false)

/** A successful primary pulse owns delivery; unavailable or failing hardware may fall back once. */
internal fun dispatchHapticPulse(enabled: Boolean, primary: () -> Boolean, fallback: () -> Unit) {
    if (!enabled) return
    if (!runCatching(primary).getOrDefault(false)) runCatching(fallback)
}

object HapticsEngine {
    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        repeat(12) {
            when (current) {
                is Activity -> return current
                is ContextWrapper -> current = current.baseContext
                else -> return null
            }
        }
        return null
    }

    private fun vibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    @Suppress("DEPRECATION")
    private fun pulse(
        context: Context,
        predefinedEffect: Int?,
        fallbackDurationMs: Long,
        fallbackAmplitude: Int = VibrationEffect.DEFAULT_AMPLITUDE,
        viewFeedbackConstant: Int,
    ) {
        dispatchHapticPulse(systemHapticsEnabled(context), primary = primary@ {
            val vib = vibrator(context) ?: return@primary false
            if (!vib.hasVibrator()) return@primary false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && predefinedEffect != null && runCatching {
                    vib.vibrate(VibrationEffect.createPredefined(predefinedEffect))
                }.isSuccess) {
                true
            } else {
                runCatching {
                    vib.vibrate(VibrationEffect.createOneShot(fallbackDurationMs, fallbackAmplitude))
                }.isSuccess
            }
        }, fallback = {
            findActivity(context)?.window?.decorView?.performHapticFeedback(viewFeedbackConstant)
        })
    }

    fun selection(context: Context) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_TICK else null,
        fallbackDurationMs = 12L,
        viewFeedbackConstant = HapticFeedbackConstants.CLOCK_TICK,
    )

    fun lightConfirm(context: Context) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_CLICK else null,
        fallbackDurationMs = 18L,
        viewFeedbackConstant = HapticFeedbackConstants.KEYBOARD_TAP,
    )

    fun success(context: Context) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_HEAVY_CLICK else null,
        fallbackDurationMs = 28L,
        fallbackAmplitude = 180,
        viewFeedbackConstant = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP,
    )

    fun error(context: Context) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_DOUBLE_CLICK else null,
        fallbackDurationMs = 36L,
        fallbackAmplitude = 220,
        viewFeedbackConstant = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS,
    )

    fun low(context: Context) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_TICK else null,
        fallbackDurationMs = 10L,
        fallbackAmplitude = 90,
        viewFeedbackConstant = HapticFeedbackConstants.CLOCK_TICK,
    )

    fun medium(context: Context) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_CLICK else null,
        fallbackDurationMs = 18L,
        fallbackAmplitude = 140,
        viewFeedbackConstant = HapticFeedbackConstants.KEYBOARD_TAP,
    )

    fun mediumStrong(context: Context) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_HEAVY_CLICK else null,
        fallbackDurationMs = 26L,
        fallbackAmplitude = 180,
        viewFeedbackConstant = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP,
    )

    fun strong(context: Context) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_DOUBLE_CLICK else null,
        fallbackDurationMs = 42L,
        fallbackAmplitude = 255,
        viewFeedbackConstant = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS,
    )

    fun toggle(context: Context, enabled: Boolean) = pulse(
        context = context,
        predefinedEffect = if (Build.VERSION.SDK_INT >= 29) {
            if (enabled) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK
        } else null,
        fallbackDurationMs = if (enabled) 16L else 10L,
        fallbackAmplitude = if (enabled) 130 else 100,
        viewFeedbackConstant = if (Build.VERSION.SDK_INT >= 34) {
            if (enabled) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else HapticFeedbackConstants.CLOCK_TICK,
    )
}
