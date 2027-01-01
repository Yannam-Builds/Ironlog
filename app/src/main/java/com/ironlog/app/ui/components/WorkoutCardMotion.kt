package com.ironlog.app.ui.components

import android.content.Context
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ironlog.app.ui.theme.LocalCardShineEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min

/**
 * Motion is decorative: it runs only when the effective rendering mode is Balanced AND the system animator
 * scale is not zero ("Remove animations"). Everything here falls back to a static, equally informative state.
 */
@Composable
fun rememberWorkoutMotionAllowed(balancedRendering: Boolean): Boolean {
    val context = LocalContext.current
    var systemMotion by remember(context) { mutableStateOf(systemAnimationsEnabled(context)) }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                systemMotion = systemAnimationsEnabled(context)
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        systemMotion = systemAnimationsEnabled(context)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return balancedRendering && systemMotion
}

internal fun systemAnimationsEnabled(context: Context): Boolean =
    runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }.getOrDefault(true)

/** Device tilt in -1..1 on both axes, relative to how the phone was being held; null while no reading. */
class TiltSource internal constructor(val available: Boolean, private val state: State<Offset?>) {
    val offset: Offset? get() = state.value
}

/**
 * Fused rotation (game rotation vector: gyro + accelerometer, no magnetometer, so no compass jumps) with a
 * low-pass filter and a slowly re-centering baseline, so the highlight drifts back when the phone is held still.
 * The listener exists only while [enabled] and the lifecycle is RESUMED; leaving composition unregisters it.
 */
@Composable
fun rememberTiltSource(enabled: Boolean): TiltSource {
    val context = LocalContext.current
    val sensorManager = remember(context) { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val sensor = remember(sensorManager) { sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) }
    val tilt = remember { mutableStateOf<Offset?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(enabled, sensor, lifecycleOwner) {
        if (!enabled || sensor == null || sensorManager == null) {
            tilt.value = null
            return@DisposableEffect onDispose { }
        }
        var filter = TiltFilter()
        val listener = object : SensorEventListener {
            private val matrix = FloatArray(9)
            private val orientation = FloatArray(3)
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, orientation)
                tilt.value = filter.next(pitch = orientation[1], roll = orientation[2])
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        var registered = false
        fun register() {
            if (!registered) registered = sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        }
        fun unregister() {
            if (registered) sensorManager.unregisterListener(listener)
            registered = false
            filter = TiltFilter()
            tilt.value = null
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> register()
                Lifecycle.Event.ON_PAUSE -> unregister()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) register()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }
    return remember(sensor, enabled) { TiltSource(available = enabled && sensor != null, state = tilt) }
}

/** Pure filter so the motion feel is unit-testable. Angles in radians. */
internal class TiltFilter(
    private val rangeRad: Float = 0.35f,
    private val smoothing: Float = 0.15f,
    private val recenter: Float = 0.004f,
) {
    private var basePitch = Float.NaN
    private var baseRoll = Float.NaN
    private var x = 0f
    private var y = 0f

    fun next(pitch: Float, roll: Float): Offset {
        if (basePitch.isNaN()) { basePitch = pitch; baseRoll = roll }
        basePitch += (pitch - basePitch) * recenter
        // Android reports roll in [-π, π]. A small rotation through that seam is still a small tilt.
        val halfTurn = PI.toFloat()
        val fullTurn = 2f * halfTurn
        val rollDelta = ((roll - baseRoll + halfTurn) % fullTurn + fullTurn) % fullTurn - halfTurn
        baseRoll += rollDelta * recenter
        val targetX = (rollDelta * (1f - recenter) / rangeRad).coerceIn(-1f, 1f)
        val targetY = ((pitch - basePitch) / rangeRad).coerceIn(-1f, 1f)
        x += (targetX - x) * smoothing
        y += (targetY - y) * smoothing
        return Offset(x, y)
    }
}

/**
 * The idle card sweeps gently even at rest. The active card follows tilt so it doesn't compete
 * with the rest and progress cues. Devices without a tilt sensor use the sweep in either state.
 */
@Composable
fun Modifier.workoutCardShine(
    accent: Color,
    tilt: TiltSource,
    motionAllowed: Boolean,
    idle: Boolean,
): Modifier {
    if (!LocalCardShineEnabled.current) return this

    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val moving = motionAllowed && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val sweep = if (moving && (idle || !tilt.available)) {
        produceState(-0.65f) {
            val started = SystemClock.elapsedRealtime()
            while (isActive) {
                value = workoutShineOffset(SystemClock.elapsedRealtime() - started)
                delay(34L)
            }
        }
    } else null
    return drawWithCache {
        val halo = Brush.radialGradient(
            colors = listOf(accent.copy(alpha = 0.26f), accent.copy(alpha = 0.10f), Color.Transparent),
            center = Offset.Zero,
            radius = maxOf(size.width, size.height) * 0.75f,
        )
        val band = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.47f to accent.copy(alpha = 0.07f),
                0.53f to accent.copy(alpha = 0.07f),
                1.00f to Color.Transparent,
            ),
            start = Offset(-size.width * 0.6f, 0f),
            end = Offset(size.width * 0.6f, size.height),
        )
        onDrawBehind {
            val t = if (moving) tilt.offset ?: Offset.Zero else Offset.Zero
            val center = Offset(size.width * (0.5f + 0.32f * t.x), size.height * (0.3f + 0.28f * t.y))
            translate(center.x, center.y) {
                drawRect(halo, topLeft = -center, size = size)
            }
            val bandX = size.width * (0.5f - 0.22f * t.x + (sweep?.value ?: 0f))
            translate(left = bandX) {
                drawRect(band, topLeft = Offset(-bandX, 0f), size = size)
            }
        }
    }
}

internal fun workoutShineOffset(elapsedMs: Long): Float {
    val halfCycleMs = 5_500L
    val cycleMs = 2 * halfCycleMs
    val position = elapsedMs % cycleMs
    val progress = minOf(position, cycleMs - position).toFloat() / halfCycleMs
    return -0.65f + 1.30f * FastOutSlowInEasing.transform(progress)
}

/** Spring press depth for touch targets; no-op when motion is off. */
@Composable
fun Modifier.pressDepth(interactionSource: InteractionSource, motionAllowed: Boolean, pressedScale: Float = 0.97f): Modifier {
    if (!motionAllowed) return this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
        label = "pressDepth",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** A local reflection that fades away after the user releases a workout control. */
@Composable
internal fun Modifier.workoutTouchGlint(
    primary: InteractionSource,
    icon: InteractionSource,
    accent: Color,
): Modifier {
    val primaryPressed by primary.collectIsPressedAsState()
    val iconPressed by icon.collectIsPressedAsState()
    val intensity = animateFloatAsState(
        if (primaryPressed || iconPressed) 1f else 0f,
        androidx.compose.animation.core.tween(if (primaryPressed || iconPressed) 100 else 350),
        label = "touch glint",
    )
    return drawBehind {
        val alpha = intensity.value
        if (alpha > 0f) {
            drawRect(Brush.radialGradient(
                listOf(accent.copy(alpha = alpha * 0.24f), Color.Transparent),
                center = if (iconPressed) Offset(size.width * .9f, size.height * .15f)
                else Offset(size.width * .5f, size.height * .76f),
                radius = maxOf(size.width, size.height) * .7f,
            ))
        }
    }
}

internal fun Modifier.workoutProgressFill(accent: Color, fraction: () -> Float): Modifier = drawBehind {
    val height = size.height * fraction().coerceIn(0f, 1f)
    if (height > 0f) {
        val top = size.height - height
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = .13f)),
                startY = top, endY = size.height),
            topLeft = Offset(0f, top),
            size = Size(size.width, height),
        )
    }
}

/**
 * One perimeter line, two meanings. Outside rest it fills clockwise from top-centre with planned-set progress;
 * during rest the same line drains with the remaining rest. [cue] (0..1) thickens it once for the final-ten-second
 * cue; [ripple] (0..1) draws one expanding ring after a newly saved set. Track stays faint so 0% is still legible.
 */
fun Modifier.workoutPerimeter(
    fraction: () -> Float,
    color: Color,
    trackColor: Color,
    cornerRadius: Dp,
    strokeWidth: Dp = 2.5.dp,
    cue: () -> Float = { 0f },
    ripple: () -> Float = { 0f },
    rippleColor: Color = color,
    showLine: Boolean = true,
): Modifier = drawWithCache {
    val baseStroke = strokeWidth.toPx()
    val inset = baseStroke / 2f + 0.5f
    val radius = (cornerRadius.toPx() - inset).coerceAtLeast(0f)
    val path = if (showLine) perimeterPath(size, inset, radius) else null
    val measure = path?.let { PathMeasure().apply { setPath(it, false) } }
    val segment = Path()
    val trackStroke = Stroke(width = baseStroke)
    onDrawWithContent {
        drawContent()
        if (path != null && measure != null) {
            drawPath(path, trackColor, style = trackStroke)
            val f = fraction().coerceIn(0f, 1f)
            if (f > 0.001f) {
                val stroke = baseStroke * (1f + 0.8f * cue().coerceIn(0f, 1f))
                segment.reset()
                measure.getSegment(0f, measure.length * f, segment, true)
                drawPath(segment, color, style = Stroke(width = stroke, cap = StrokeCap.Round))
            }
        }
        val r = ripple().coerceIn(0f, 1f)
        if (r > 0f && r < 1f) {
            val maxRadius = maxOf(size.width, size.height) * 0.8f
            drawCircle(
                color = rippleColor.copy(alpha = 0.22f * (1f - r)),
                radius = maxRadius * r,
                center = Offset(size.width / 2f, size.height / 2f),
                style = Stroke(width = baseStroke * 3f * (1f - r) + 1f),
            )
        }
    }
}

/** Rounded-rect outline starting at top-centre and running clockwise, so progress reads like a clock. */
internal fun perimeterPath(size: Size, inset: Float, radius: Float): Path {
    val left = inset
    val top = inset
    val right = size.width - inset
    val bottom = size.height - inset
    val r = min(radius, min((right - left) / 2f, (bottom - top) / 2f)).coerceAtLeast(0f)
    return Path().apply {
        moveTo((left + right) / 2f, top)
        lineTo(right - r, top)
        if (r > 0f) arcTo(Rect(right - 2 * r, top, right, top + 2 * r), -90f, 90f, false)
        lineTo(right, bottom - r)
        if (r > 0f) arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
        lineTo(left + r, bottom)
        if (r > 0f) arcTo(Rect(left, bottom - 2 * r, left + 2 * r, bottom), 90f, 90f, false)
        lineTo(left, top + r)
        if (r > 0f) arcTo(Rect(left, top, left + 2 * r, top + 2 * r), 180f, 90f, false)
        lineTo((left + right) / 2f, top)
    }
}

internal fun nearlyEqual(a: Float, b: Float): Boolean = abs(a - b) < 0.0005f
