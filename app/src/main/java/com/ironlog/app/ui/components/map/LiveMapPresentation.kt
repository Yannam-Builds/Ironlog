package com.ironlog.app.ui.components.map

import android.animation.ValueAnimator
import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.exp
import com.ironlog.app.domain.cardio.CardioRouteSample

/** A stationary/uncertain fix is a dot. Travel course, not phone rotation alone, enables the arrow. */
@Composable
internal fun rememberTravelHeading(sample: CardioRouteSample?, fresh: Boolean): Double? {
    val filter = remember { MapTravelMotion() }
    var motion by remember { mutableStateOf(MapTravelState()) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(sample, fresh) { motion = filter.observe(sample, fresh) }
    LaunchedEffect(fresh, sample != null) {
        while (fresh && sample != null) { now = SystemClock.elapsedRealtime(); delay(500) }
    }
    val evidenceFresh = fresh && sample != null && maxOf(now, SystemClock.elapsedRealtime()) - sample.elapsedRealtimeMs in 0..3000
    val position = sample?.let { MapCoordinate(it.latitude, it.longitude) }
    val rotation = rememberMapFacing(position, evidenceFresh && motion.moving)
    var rotationAtFix by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(sample?.elapsedRealtimeMs, sample?.bootCount, motion.moving) { rotationAtFix = rotation }
    LaunchedEffect(rotation) { if (rotationAtFix == null) rotationAtFix = rotation }
    return motion.bearing?.takeIf { motion.moving && evidenceFresh }?.let {
        MapTravelMotion.fusedBearing(it, rotationAtFix, rotation)
    }
}

/** A single sensor subscription only while this map is resumed and has a fresh location. */
@Composable
internal fun rememberMapFacing(position: MapCoordinate?, fresh: Boolean): Double? {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestPosition by rememberUpdatedState(position)
    var heading by remember { mutableStateOf<Double?>(null) }
    var lastReading by remember { mutableLongStateOf(0L) }
    DisposableEffect(lifecycle, fresh, view) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: manager?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        var registered = false
        val rotation = FloatArray(9)
        val screenRotation = FloatArray(9)
        val orientation = FloatArray(3)
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                if (accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) heading = null
            }
            override fun onSensorChanged(event: SensorEvent) {
                if (!fresh || event.accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) {
                    heading = null; return
                }
                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastReading
                if (elapsed in 0..59) return
                val coordinate = latestPosition?.takeIf { it.valid } ?: return
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                val axes = when (view.display?.rotation) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                if (!SensorManager.remapCoordinateSystem(rotation, axes.first, axes.second, screenRotation)) return
                SensorManager.getOrientation(screenRotation, orientation)
                val declination = GeomagneticField(coordinate.latitude.toFloat(), coordinate.longitude.toFloat(),
                    0f, System.currentTimeMillis()).declination.toDouble()
                val next = MapDisplayMotion.trueHeading(Math.toDegrees(orientation[0].toDouble()), declination) ?: return
                heading = heading?.takeIf { elapsed < 3000 }?.let {
                    MapDisplayMotion.bearing(it, next, 1.0 - exp(-elapsed / 160.0))
                } ?: next
                lastReading = now
            }
        }
        fun sync() {
            val active = fresh && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (active && !registered && sensor != null) {
                registered = manager?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI) == true
            } else if (!active && registered) {
                manager?.unregisterListener(listener); registered = false; heading = null
            }
        }
        val observer = LifecycleEventObserver { _, _ -> sync() }
        lifecycle.addObserver(observer); sync()
        onDispose { lifecycle.removeObserver(observer); manager?.unregisterListener(listener); heading = null }
    }
    LaunchedEffect(fresh) {
        while (fresh) {
            delay(500)
            if (SystemClock.elapsedRealtime() - lastReading > 3000) heading = null
        }
    }
    return heading.takeIf { fresh }
}

/** Marker and follow camera consume the same bounded, frame-timed position. */
@Composable
internal fun rememberSmoothMapPosition(target: MapCoordinate?, fresh: Boolean): MapCoordinate? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var displayed by remember { mutableStateOf(target) }
    var previousFixTime by remember { mutableLongStateOf(0L) }
    LaunchedEffect(target, fresh, resumed) {
        val now = SystemClock.elapsedRealtime()
        val from = displayed
        val interval = now - previousFixTime
        previousFixTime = now
        if (target == null || from == null || !fresh || !resumed || !ValueAnimator.areAnimatorsEnabled()) {
            displayed = target; return@LaunchedEffect
        }
        val meters = FloatArray(1)
        android.location.Location.distanceBetween(from.latitude, from.longitude, target.latitude, target.longitude, meters)
        val duration = MapDisplayMotion.durationMs(interval, meters[0].toDouble())
        if (duration == 0) { displayed = target; return@LaunchedEffect }
        val start = withFrameNanos { it }
        do {
            val elapsed = withFrameNanos { it } - start
            val t = (elapsed / (duration * 1_000_000.0)).coerceIn(0.0, 1.0)
            displayed = MapDisplayMotion.position(from, target, t)
        } while (t < 1.0)
    }
    return displayed
}
