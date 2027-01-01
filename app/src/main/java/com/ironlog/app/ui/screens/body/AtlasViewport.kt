package com.ironlog.app.ui.screens.body

import android.content.Context
import android.opengl.GLSurfaceView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ironlog.app.ui.context.useTheme

internal data class AtlasCamera(
    val yaw: Float = 0f, val pitch: Float = 0f, val scale: Float = 1f,
    val x: Float = 0f, val y: Float = 0f,
) {
    companion object {
        val Saver = listSaver<AtlasCamera, Float>(
            save = { listOf(it.yaw, it.pitch, it.scale, it.x, it.y) },
            restore = { AtlasCamera(it[0], it[1], it[2], it[3], it[4]) },
        )
    }

    fun magnify(factor: Float, focusX: Float = .5f, focusY: Float = .5f, dx: Float = 0f, dy: Float = 0f): AtlasCamera {
        val next = (scale * factor).coerceIn(1f, 5f)
        val limit = (next - 1f) / 2f
        val ratio = next / scale
        fun move(old: Float, focus: Float, d: Float) =
            (old * ratio + (.5f - focus) * (ratio - 1f) + d).coerceIn(-limit, limit)
        return copy(scale = next, x = move(x, focusX, dx), y = move(y, focusY, dy))
    }
    fun turn(degrees: Float, tilt: Float = 0f) =
        copy(yaw = (yaw + degrees) % 360f, pitch = (pitch + tilt).coerceIn(-45f, 45f))
}

@Composable
internal fun AtlasPlate(
    side: BodySide,
    readiness: Map<String, Double>,
    painFlags: Set<String>,
    modifier: Modifier,
    camera: State<AtlasCamera>? = null,
    selectedId: String? = null,
    heat: Boolean = false,
    onSelect: (AtlasMuscle?) -> Unit,
) {
    val latest by rememberUpdatedState(onSelect)
    Box(modifier.clipToBounds().pointerInput(side, camera) {
        detectTapGestures { point ->
            val pose = camera?.value ?: AtlasCamera()
            val t = computeBodyTransform(size.width.toFloat(), size.height.toFloat(), side.viewBox,
                verticalAnchor = VerticalAnchor.CENTER)
            // Invert the zoom about the canvas centre before applying the shared fit transform.
            val centre = Offset(size.width * .5f, size.height * .5f)
            val delta = Offset(pose.x * size.width, pose.y * size.height)
            val local = centre + (point - centre - delta) / pose.scale
            val x = side.viewBox.x + (local.x - t.offsetX) / t.scale
            val y = side.viewBox.y + (local.y - t.offsetY) / t.scale
            latest(hitTestBodyPiece(side.pieces, x, y)?.muscle)
        }
    }) {
        BodyHalfCanvas(side.pieces, side.viewBox, readiness, Modifier.fillMaxSize().graphicsLayer {
            val pose = camera?.value ?: return@graphicsLayer
            scaleX = pose.scale
            scaleY = pose.scale
            translationX = size.width * pose.x
            translationY = size.height * pose.y
        }, painFlags = painFlags, verticalAnchor = VerticalAnchor.CENTER, selectedId = selectedId, heat = heat)
    }
}

private class AtlasSurface(context: Context) : GLSurfaceView(context) {
    var onFailure: () -> Unit = {}
    private val atlas = AtlasGlRenderer { post { if (isAttachedToWindow) onFailure() } }

    init {
        setEGLContextClientVersion(2)
        setRenderer(atlas)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun display(scene: AtlasGlScene) {
        if (atlas.submit(scene)) requestRender()
    }

    fun select(x: Float, y: Float, callback: (String?) -> Unit) = queueEvent {
        val hit = atlas.pick(x, y)
        post { if (isAttachedToWindow) callback(hit) }
    }
}

@Composable
internal fun AtlasOrbit(
    dataset: BodyMapDataset, mesh: AtlasGlMesh, readiness: Map<String, Double>, flagged: Set<String>,
    camera: State<AtlasCamera>, selectedId: String?, heat: Boolean, active: Boolean,
    onFailure: () -> Unit, onSelect: (String?) -> Unit,
) {
    val c = useTheme()
    val colors = remember(c, dataset, readiness, flagged, heat) {
        dataset.muscles.mapValues { (_, muscle) ->
            c.atlasColor(muscle.estimate(readiness), muscle.key in flagged, heat).toArgb()
        }
    }
    val pain = remember(dataset, flagged) { dataset.muscles.filterValues { it.key in flagged }.keys }
    val background = c.card.toArgb()
    val detail = lerp(c.card, c.subtext, .065f).toArgb()
    val accent = c.accent.toArgb()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentFailure by rememberUpdatedState(onFailure)
    val currentSelect by rememberUpdatedState(onSelect)
    var surface by remember { mutableStateOf<AtlasSurface?>(null) }
    DisposableEffect(lifecycle, surface) {
        val view = surface
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        factory = { context -> AtlasSurface(context).also { it.onFailure = { currentFailure() }; surface = it } },
        modifier = Modifier.fillMaxSize(),
        update = { view ->
            // Read camera only here so drags do not recompose the viewer or the controls.
            if (active) {
                val pose = camera.value
                view.display(AtlasGlScene(mesh, pose.yaw, pose.pitch, pose.scale, pose.x, pose.y,
                    colors, pain, selectedId, background, detail, accent))
            }
        },
    )
    if (!active) return
    // Keep gestures in Compose. The renderer reads the surface ID at the same normalized point.
    Box(Modifier.fillMaxSize().testTag("atlas-3d").semantics {
        contentDescription = "3D muscle map. Drag to rotate or choose a muscle below."
    }.pointerInput(Unit) {
        detectTapGestures { tap ->
            surface?.select(tap.x / size.width, tap.y / size.height) { currentSelect(it) }
        }
    })
}

@Composable
internal fun Modifier.atlasGestures(
    orbit: Boolean, camera: MutableState<AtlasCamera>,
): Modifier {
    return pointerInput(orbit, camera) {
        awaitEachGesture {
            val start = awaitFirstDown(requireUnconsumed = false).position
            // Consume deltas against the previous event, even when several arrive in one frame.
            var current = camera.value
            var moved = false
            var multiple = false
            do {
                val event = awaitPointerEvent()
                val fingers = event.changes.count { it.pressed }
                if (fingers == 0) break
                if (fingers > 1) multiple = true
                if (multiple && fingers < 2) continue
                val centre = event.calculateCentroid(useCurrent = false)
                if (!centre.x.isFinite() || !centre.y.isFinite()) continue
                if (!moved && !multiple && (centre - start).getDistance() <= viewConfiguration.touchSlop) continue
                moved = true
                val pan = event.calculatePan()
                val x = pan.x / size.width
                val y = pan.y / size.height
                current = when {
                    !orbit || multiple -> current.magnify(event.calculateZoom(), centre.x / size.width, centre.y / size.height, x, y)
                    current.scale > 1f -> current.turn(x * 220f).magnify(1f, dy = y)
                    else -> current.turn(x * 220f, y * 100f)
                }
                event.changes.forEach { it.consume() }
                camera.value = current
            } while (true)
        }
    }
}
