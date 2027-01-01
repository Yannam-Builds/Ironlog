package com.ironlog.app.ui.screens.body

import android.content.Context
import android.graphics.Region
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.ironlog.app.domain.intelligence.RecoveryReadinessPolicy
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.IronLogThemeTokens
import kotlin.math.ceil
import kotlin.math.floor

// ── Shared types ─────────────────────────────────────────────────────────────

internal data class ViewBox(val x: Float, val y: Float, val width: Float, val height: Float)
internal val ATLAS_VIEWBOX = ViewBox(0f, 0f, 528f, 1024f)

internal class BodyPathPiece(
    val region: String,
    val path: Path,
    val muscle: AtlasMuscle? = null,
    val side: String? = null,
    val outline: Boolean = false,
) {
    val bounds = path.getBounds()
    // Paths are immutable after loading. Only allocate a mask for a candidate under a tap.
    private val mask by lazy {
        val clip = Region(floor(bounds.left).toInt(), floor(bounds.top).toInt(),
            ceil(bounds.right).toInt(), ceil(bounds.bottom).toInt())
        Region().apply { setPath(path.asAndroidPath(), clip) }
    }
    fun contains(x: Float, y: Float) = bounds.contains(Offset(x, y)) &&
        mask.contains(floor(x).toInt(), floor(y).toInt())
}
internal data class BodySide(val pieces: List<BodyPathPiece>, val viewBox: ViewBox = ATLAS_VIEWBOX)
internal data class BodyMapDataset(val front: BodySide, val back: BodySide, val muscles: Map<String, AtlasMuscle>)

internal fun String.toNormalizedPath(): Path = PathParser().parsePathString(this).toPath()

/** Last painted surface wins. Unscored anatomy can be identified, decoration cannot. */
internal fun hitTestBodyPiece(pieces: List<BodyPathPiece>, svgX: Float, svgY: Float): BodyPathPiece? =
    pieces.lastOrNull { (it.muscle != null || it.region.isNotBlank()) && it.contains(svgX, svgY) }

// ── Transform helpers ─────────────────────────────────────────────────────────
//
//  SVG viewBox → canvas mapping:
//    canvas_x = offsetX + (svg_x - viewBox.x) * scale
//    canvas_y = offsetY + (svg_y - viewBox.y) * scale
//
//  Compose withTransform:  translate(a, b) then scale(s)  maps a draw-point P to:
//    pixel = (a + P.x * s,  b + P.y * s)
//
//  Setting  a = offsetX - viewBox.x * scale,  b = offsetY - viewBox.y * scale,  s = scale
//  gives exactly the desired mapping.
//
//  We use uniform (aspect-preserving) scale so the figures are never stretched.

internal data class BodyTransform(val scale: Float, val offsetX: Float, val offsetY: Float)
internal enum class VerticalAnchor { TOP, CENTER, BOTTOM }

private const val BODY_MAP_SCALE_FRACTION = 0.93f

/** Bounds for the named anatomy details. The atlas has a fixed viewport. */
internal fun computeTightViewBox(
    pieces: List<BodyPathPiece>,
    padding: Float = 12f,
    samplesPerContour: Int = 512,
): ViewBox? {
    if (pieces.isEmpty()) return null
    var minX =  Float.MAX_VALUE; var minY =  Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
    val pm = android.graphics.PathMeasure()
    val pos = FloatArray(2)
    for (piece in pieces) {
        val ap = piece.path.asAndroidPath()
        pm.setPath(ap, false)
        do {
            val len = pm.length
            if (len <= 0f) continue
            for (i in 0..samplesPerContour) {
                val d = (i / samplesPerContour.toFloat()) * len
                if (pm.getPosTan(d, pos, null)) {
                    if (pos[0] < minX) minX = pos[0]
                    if (pos[1] < minY) minY = pos[1]
                    if (pos[0] > maxX) maxX = pos[0]
                    if (pos[1] > maxY) maxY = pos[1]
                }
            }
        } while (pm.nextContour())
    }
    if (!minX.isFinite() || !minY.isFinite() || !maxX.isFinite() || !maxY.isFinite()) return null
    return ViewBox(
        x      = minX - padding,
        y      = minY - padding,
        width  = (maxX - minX) + padding * 2,
        height = (maxY - minY) + padding * 2,
    )
}

internal fun computeBodyTransform(
    canvasW: Float,
    canvasH: Float,
    viewBox: ViewBox,
    fitWidth: Float = viewBox.width,
    fitHeight: Float = viewBox.height,
    verticalAnchor: VerticalAnchor = VerticalAnchor.TOP,
): BodyTransform {
    if (viewBox.width <= 0f || viewBox.height <= 0f || fitWidth <= 0f || fitHeight <= 0f) {
        return BodyTransform(1f, 0f, 0f)
    }
    val scaleX = canvasW / fitWidth
    val scaleY = canvasH / fitHeight

    // Fit each side into the same canonical box when fitWidth/fitHeight are shared.
    val scale  = minOf(scaleX, scaleY) * BODY_MAP_SCALE_FRACTION

    val offsetX = (canvasW - viewBox.width * scale) / 2f

    val offsetY = when (verticalAnchor) {
        VerticalAnchor.TOP -> 0f
        VerticalAnchor.CENTER -> (canvasH - viewBox.height * scale) / 2f
        VerticalAnchor.BOTTOM -> (canvasH - viewBox.height * scale)
    }

    return BodyTransform(scale, offsetX, offsetY)
}

// ── Readiness normalisation (group keys → body-map region keys) ───────────────

internal fun buildDisplayReadiness(bodyReadiness: Map<String, Double>): Map<String, Double> =
    BODY_REGIONS.mapNotNull { region ->
        bodyReadiness[region.key]?.takeIf(Double::isFinite)?.coerceIn(0.0, 1.0)?.let { region.key to it }
    }.toMap()

@Volatile private var cachedBodyMapDataset: BodyMapDataset? = null
private val bodyMapLoadLock = Any()

@Composable
internal fun rememberBodyMapDataset(context: Context): BodyMapDataset? =
    androidx.compose.runtime.produceState<BodyMapDataset?>(cachedBodyMapDataset, context.applicationContext) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            synchronized(bodyMapLoadLock) {
                cachedBodyMapDataset ?: loadBodyMapDataset(context.applicationContext)?.also { cachedBodyMapDataset = it }
            }
        }
    }.value

internal fun loadBodyMapDataset(context: Context): BodyMapDataset? = try {
    val atlas = context.assets.open("ironlog/atlas/projections.json").bufferedReader().use {
        parseAtlasProjection(it.readText())
    }
    fun convert(contours: List<AtlasContour>) = BodySide(contours.map { piece ->
        val path = piece.path.toNormalizedPath().apply { fillType = PathFillType.EvenOdd }
        BodyPathPiece(piece.muscle?.key.orEmpty(), path, piece.muscle, piece.side, piece.outline)
    })
    BodyMapDataset(convert(atlas.front), convert(atlas.back), atlas.muscles)
} catch (error: Exception) {
    timber.log.Timber.e(error, "Unable to load muscle projections")
    null
}

// Single-ink anatomy is independent of performance. The heat layer alone uses recovery thresholds.
internal val AtlasJade = Color(0xFF10855F)
internal fun IronLogThemeTokens.atlasColor(value: Double?, flagged: Boolean, heat: Boolean): Color = when {
    flagged -> danger
    !heat -> AtlasJade
    value == null -> lerp(card, subtext, .66f)
    value >= RecoveryReadinessPolicy.READY / 100.0 -> success
    value >= RecoveryReadinessPolicy.RECOVERING / 100.0 -> warning
    else -> danger
}

@Composable
internal fun BodyHalfCanvas(
    pieces: List<BodyPathPiece>,
    viewBox: ViewBox,
    readiness: Map<String, Double>,
    modifier: Modifier = Modifier,
    fitWidth: Float = viewBox.width,
    fitHeight: Float = viewBox.height,
    painFlags: Set<String> = emptySet(),
    verticalAnchor: VerticalAnchor = VerticalAnchor.TOP,
    selectedId: String? = null,
    heat: Boolean = false,
    cacheRaster: Boolean = false,
) {
    val c = useTheme()
    val flagged = remember(painFlags) { bodyPainRegions(painFlags) }
    Spacer(modifier.drawWithCache {
        val t = computeBodyTransform(size.width, size.height, viewBox, fitWidth, fitHeight, verticalAnchor)
        val seam = Stroke(width = (.84.dp.toPx() / t.scale).coerceIn(1.65f, 3.3f), join = StrokeJoin.Round)
        val outlineStroke = Stroke(width = seam.width * .68f, join = StrokeJoin.Round)
        val outlineColor = lerp(c.card, c.subtext, .18f)
        val detailColor = lerp(c.card, c.subtext, .10f)
        val stripeColor = c.card.copy(alpha = .6f)
        val fills = pieces.map { piece ->
            val isPain = piece.region in flagged
            when {
                piece.muscle == null -> Color.Unspecified
                piece.muscle.id == selectedId && !isPain -> c.accent
                else -> c.atlasColor(readiness[piece.region], isPain, heat)
            }
        }
        val drawBody: DrawScope.() -> Unit = {
            withTransform({
                translate(t.offsetX - viewBox.x * t.scale, t.offsetY - viewBox.y * t.scale)
                scale(t.scale, t.scale, pivot = Offset.Zero)
            }) {
                pieces.forEachIndexed { index, piece ->
                    if (piece.muscle == null) {
                        drawPath(piece.path, if (piece.outline) outlineColor else detailColor, style = outlineStroke)
                        return@forEachIndexed
                    }
                    drawPath(piece.path, fills[index])
                    if (piece.region in flagged) {
                        val b = piece.bounds
                        clipPath(piece.path) {
                            var y = b.top - b.width
                            while (y < b.bottom) {
                                drawLine(stripeColor, Offset(b.left, y), Offset(b.right, y + b.width), 2.4f)
                                y += 12f
                            }
                        }
                    }
                    drawPath(piece.path, if (piece.muscle.id == selectedId) c.text else c.card, style = seam)
                }
            }
        }
        if (cacheRaster && pieces.isNotEmpty() && size.width >= 1f && size.height >= 1f) {
            // Submit one texture per static Home figure while the list moves.
            val bitmap = ImageBitmap(size.width.toInt(), size.height.toInt())
            CanvasDrawScope().draw(this, layoutDirection, Canvas(bitmap), size, drawBody)
            bitmap.prepareToDraw()
            onDrawBehind { drawImage(bitmap) }
        } else {
            onDrawBehind(drawBody)
        }
    })
}
