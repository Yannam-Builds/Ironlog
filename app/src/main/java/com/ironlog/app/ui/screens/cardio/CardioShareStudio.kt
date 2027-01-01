package com.ironlog.app.ui.screens.cardio

import androidx.core.graphics.scale
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.coroutines.resume
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.ironlog.app.R
import com.ironlog.app.data.export.RouteShareRedactor
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.components.map.CardioMapLayer
import com.ironlog.app.ui.components.map.MapCoordinate
import com.ironlog.app.ui.components.map.MapProviderConfig
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.ui.components.IronLogSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** Everything the card may show. Points are redacted here, never in the UI, when endpoints are hidden. */
internal data class ShareCardSource(
    val title: String,
    val sport: CardioSport,
    val metrics: CardioMetrics,
    val unit: CardioDistanceUnit,
    val points: List<CardioTrackPoint>,
    val startedAtMs: Long?,
)

internal enum class ShareAspect(val label: String, val ratio: Float) { STORY("9:16", 9f / 16f), PORTRAIT("4:5", 4f / 5f), SQUARE("1:1", 1f) }
internal enum class ShareBackground(val label: String) { CLEAR("Clear"), DARK("Dark"), LIGHT("Light"), GLOW("Glow"), PHOTO("Photo"), MAP("Map") }
internal enum class ShareLayer(val label: String) { ROUTE("Route"), STATS("Stats"), LOGO("IronLog"), TITLE("Title"), STICKER("Image") }
internal enum class StatsStyle(val label: String) { STACKED("Stacked"), ROW("Row"), MINIMAL("Line") }
internal enum class ShareStat(val label: String) { DISTANCE("Distance"), PACE("Pace"), SPEED("Speed"), TIME("Time"), ELEVATION("Elev gain") }
internal enum class ShareTemplate(val label: String) { CLASSIC("Classic"), TOP("Top stats"), ROUTE_ONLY("Route only"), MINIMAL("Minimal") }

/** Placement as fractions of the canvas, measured from its centre, so any aspect or export size keeps the layout. */
internal data class Placement(val x: Float, val y: Float, val scale: Float = 1f, val rotation: Float = 0f, val visible: Boolean = true)

private fun templatePlacements(template: ShareTemplate): Map<ShareLayer, Placement> = when (template) {
    ShareTemplate.CLASSIC -> mapOf(
        ShareLayer.TITLE to Placement(0f, -.40f), ShareLayer.STATS to Placement(0f, -.17f),
        ShareLayer.ROUTE to Placement(0f, .14f), ShareLayer.LOGO to Placement(0f, .41f), ShareLayer.STICKER to Placement(.28f, -.30f))
    ShareTemplate.TOP -> mapOf(
        ShareLayer.TITLE to Placement(0f, -.42f, visible = false), ShareLayer.STATS to Placement(0f, -.33f),
        ShareLayer.ROUTE to Placement(0f, .06f, 1.1f), ShareLayer.LOGO to Placement(0f, .42f), ShareLayer.STICKER to Placement(.28f, .30f))
    ShareTemplate.ROUTE_ONLY -> mapOf(
        ShareLayer.TITLE to Placement(0f, -.40f, visible = false), ShareLayer.STATS to Placement(0f, -.2f, visible = false),
        ShareLayer.ROUTE to Placement(0f, 0f, 1.15f), ShareLayer.LOGO to Placement(0f, .42f, .8f, visible = false),
        ShareLayer.STICKER to Placement(.28f, -.30f))
    ShareTemplate.MINIMAL -> mapOf(
        ShareLayer.TITLE to Placement(-.02f, .30f), ShareLayer.STATS to Placement(-.02f, .37f),
        ShareLayer.ROUTE to Placement(0f, -.06f, .95f), ShareLayer.LOGO to Placement(0f, -.42f, .8f), ShareLayer.STICKER to Placement(.28f, .30f))
}

/** Map coordinates for the card; hidden endpoints use the same 200 m redactor as GPX sharing. */
internal fun shareSegments(points: List<CardioTrackPoint>, hideEndpoints: Boolean): List<List<MapCoordinate>> =
    if (!hideEndpoints) cardioRouteSegments(points)
    else RouteShareRedactor.redact(points).segments.map { segment -> segment.map { MapCoordinate(it.sample.latitude, it.sample.longitude) } }
        .filter { it.size >= 2 }

/** Equirectangular fit into a box; fine at activity scale, where Mercator distortion is negligible. */
internal fun projectRoute(segments: List<List<MapCoordinate>>, size: Size, padding: Float): List<List<Offset>> {
    val all = segments.flatten().filter { it.valid }
    if (all.size < 2) return emptyList()
    val midLat = Math.toRadians((all.minOf { it.latitude } + all.maxOf { it.latitude }) / 2)
    val xs = all.map { it.longitude * cos(midLat) }
    val minX = xs.min(); val maxX = xs.max(); val minY = all.minOf { it.latitude }; val maxY = all.maxOf { it.latitude }
    val spanX = (maxX - minX).coerceAtLeast(1e-9); val spanY = (maxY - minY).coerceAtLeast(1e-9)
    val k = min((size.width - 2 * padding) / spanX, (size.height - 2 * padding) / spanY)
    val ox = (size.width - spanX * k) / 2; val oy = (size.height - spanY * k) / 2
    return segments.map { seg -> seg.filter { it.valid }.map { p ->
        Offset((ox + (p.longitude * cos(midLat) - minX) * k).toFloat(), (oy + (maxY - p.latitude) * k).toFloat())
    } }.filter { it.size >= 2 }
}

internal fun shareStatValue(stat: ShareStat, source: ShareCardSource): Pair<String, String>? {
    val m = source.metrics; val unit = source.unit
    val distanceUnit = if (unit == CardioDistanceUnit.KILOMETERS) "km" else "mi"
    return when (stat) {
        ShareStat.DISTANCE -> if (m.distanceMeters <= 0) null else String.format(Locale.US, "%.2f", m.distanceMeters / unit.meters) to distanceUnit
        ShareStat.PACE -> m.paceSecondsPerUnit(unit)?.let { paceLabel(it, unit).substringBefore(" /") to "/$distanceUnit" }
        ShareStat.SPEED -> if (m.distanceMeters <= 0) null else String.format(Locale.US, "%.1f", m.speedPerHour(unit)) to (if (unit == CardioDistanceUnit.KILOMETERS) "km/h" else "mph")
        ShareStat.TIME -> cardioTime(m.activeDurationMs) to ""
        ShareStat.ELEVATION -> m.elevationGainMeters?.let { cardioElevationParts(it, unit) }
    }
}

@Composable
private fun RouteArt(projected: List<List<Offset>>, space: Float, color: Color, widthDp: Float, glow: Boolean, markers: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val w = widthDp.dp.toPx()
        // Points live in a `space`-wide coordinate system; scale them to whatever size this layer draws at.
        val k = size.width / space
        val scaled = projected.map { seg -> seg.map { Offset(it.x * k, it.y * k) } }
        scaled.forEach { segment ->
            val path = Path().apply { moveTo(segment.first().x, segment.first().y); segment.drop(1).forEach { lineTo(it.x, it.y) } }
            if (glow) drawPath(path, color.copy(alpha = .28f), style = Stroke(w * 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (markers && scaled.isNotEmpty()) {
            val start = scaled.first().first(); val end = scaled.last().last()
            drawCircle(Color.White, w * 1.5f, start); drawCircle(color, w * 1.5f, start, style = Stroke(w * .8f))
            drawCircle(Color.White, w * 1.7f, end); drawCircle(color, w * 1.1f, end)
        }
    }
}

@Composable
private fun StatsBlock(items: List<Pair<String, Pair<String, String>>>, style: StatsStyle, color: Color, shadow: Boolean) {
    val halo = if (shadow) Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 2f), 10f) else null
    val label = TextStyle(color = color.copy(alpha = .82f), fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.2.sp, shadow = halo)
    val value = TextStyle(color = color, fontWeight = FontWeight.Black, letterSpacing = (-.5).sp, shadow = halo)
    when (style) {
        StatsStyle.STACKED -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { (name, v) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(name.uppercase(), style = label)
                    Text(if (v.second.isBlank() || v.second.startsWith("/")) v.first + v.second.let { if (it.isBlank()) "" else " $it" } else "${v.first} ${v.second}",
                        style = value.copy(fontSize = 34.sp), textAlign = TextAlign.Center)
                }
            }
        }
        StatsStyle.ROW -> Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Top) {
            items.forEach { (name, v) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(name, style = label.copy(letterSpacing = .3.sp))
                    Text(v.first, style = value.copy(fontSize = 30.sp))
                    if (v.second.isNotBlank()) Text(v.second.removePrefix("/"), style = label.copy(fontSize = 13.sp, letterSpacing = 0.sp))
                }
            }
        }
        StatsStyle.MINIMAL -> Text(items.joinToString("  ·  ") { (_, v) -> listOf(v.first, v.second).filter { it.isNotBlank() }.joinToString(" ") },
            style = value.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = .2.sp))
    }
}

/** The real IronLog wordmark: IRON tinted to the card text colour, LOG in brand orange unless mono. */
@Composable
private fun LogoMark(textColor: Color, mono: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.semantics { contentDescription = "IronLog" }) {
        Image(painterResource(R.drawable.logo_iron), null, Modifier.height(22.dp), colorFilter = ColorFilter.tint(textColor))
        Image(painterResource(R.drawable.logo_log), null, Modifier.height(22.dp), colorFilter = if (mono) ColorFilter.tint(textColor) else null)
    }
}

@Composable
private fun TitleBlock(source: ShareCardSource, color: Color, shadow: Boolean) {
    val halo = if (shadow) Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 2f), 10f) else null
    val date = source.startedAtMs?.let {
        DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault()).format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(source.title, style = TextStyle(color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold, shadow = halo),
            maxLines = 2, textAlign = TextAlign.Center)
        Text(listOfNotNull(date, source.sport.displayName).joinToString(" · "),
            style = TextStyle(color = color.copy(alpha = .8f), fontSize = 12.sp, shadow = halo))
    }
}

/** One movable layer: drag with one finger, pinch to resize, twist to rotate; tap selects it. */
@Composable
private fun BoxScope.MovableLayer(
    layer: ShareLayer,
    placements: SnapshotStateMap<ShareLayer, Placement>,
    selected: Boolean,
    showSelection: Boolean,
    locked: Boolean,
    onSelect: () -> Unit,
    content: @Composable () -> Unit,
) {
    val p = placements[layer] ?: return
    if (!p.visible) return
    val c = useTheme()
    BoxWithConstraints(Modifier.matchParentSize()) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        Box(Modifier.align(Alignment.Center)
            .offset { IntOffset((p.x * w).toInt(), (p.y * h).toInt()) }
            .then(if (locked) Modifier else Modifier
                .pointerInput(layer, w, h) { detectTapGestures { onSelect() } }
                .pointerInput(layer, w, h) {
                    detectTransformGestures { _, pan, zoom, rotation ->
                        onSelect()
                        val now = placements[layer] ?: return@detectTransformGestures
                        placements[layer] = now.copy(x = (now.x + pan.x / w).coerceIn(-.6f, .6f), y = (now.y + pan.y / h).coerceIn(-.6f, .6f),
                            scale = (now.scale * zoom).coerceIn(.25f, 4f), rotation = now.rotation + rotation)
                    }
                })
            .graphicsLayer { scaleX = p.scale; scaleY = p.scale; rotationZ = p.rotation }
            .then(if (selected && showSelection) Modifier.border(1.5.dp, c.accent, RoundedCornerShape(6.dp)) else Modifier)
            .padding(6.dp)
            .testTag("share-layer-${layer.name.lowercase()}")) { content() }
    }
}

/** Snapshot of the map behind the route; returns the bitmap and the route in bitmap pixels. */
internal class MapCard(val bitmap: Bitmap, val route: List<List<Offset>>)

internal suspend fun renderMapCard(context: Context, segments: List<List<MapCoordinate>>, widthPx: Int, heightPx: Int,
                                  layer: CardioMapLayer, dark: Boolean,
                                  styleOverride: org.maplibre.android.maps.Style.Builder? = null): MapCard? =
    kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val all = segments.flatten().filter { it.valid }
        if (all.size < 2 || widthPx < 64 || heightPx < 64) { cont.resume(null ); return@suspendCancellableCoroutine }
        org.maplibre.android.MapLibre.getInstance(context.applicationContext)
        val n = all.maxOf { it.latitude }; val s = all.minOf { it.latitude }; val e = all.maxOf { it.longitude }; val w = all.minOf { it.longitude }
        val padLat = max((n - s) * .35, .002); val padLon = max((e - w) * .35, .002)
        val logicalW = widthPx / 2; val logicalH = heightPx / 2
        val builder = styleOverride ?: if (layer == CardioMapLayer.SATELLITE) org.maplibre.android.maps.Style.Builder().fromJson(MapProviderConfig.satelliteStyleJson())
            else org.maplibre.android.maps.Style.Builder().fromUri(MapProviderConfig.styleUrl(dark))
        val options = org.maplibre.android.snapshotter.MapSnapshotter.Options(logicalW, logicalH)
            .withStyleBuilder(builder).withPixelRatio(2f).withLogo(false)
            .withRegion(org.maplibre.android.geometry.LatLngBounds.from(n + padLat, e + padLon, s - padLat, w - padLon))
        val snapshotter = org.maplibre.android.snapshotter.MapSnapshotter(context, options)
        cont.invokeOnCancellation { snapshotter.cancel() }
        snapshotter.start({ snap ->
            val bitmap = snap.bitmap
            // pixelForLatLng may answer in logical or physical pixels depending on SDK build: probe the centre once.
            val probe = snap.pixelForLatLng(org.maplibre.android.geometry.LatLng((n + s) / 2, (e + w) / 2))
            val k = if (probe.x < logicalW * .75f) bitmap.width / logicalW.toFloat() else 1f
            val route = segments.map { seg -> seg.filter { it.valid }.map {
                val pt = snap.pixelForLatLng(org.maplibre.android.geometry.LatLng(it.latitude, it.longitude)); Offset(pt.x * k, pt.y * k)
            } }.filter { it.size >= 2 }
            if (cont.isActive) cont.resume(MapCard(bitmap, route))
        }, { _ -> if (cont.isActive) cont.resume(null) })
    }

private suspend fun loadPickedBitmap(context: Context, uri: android.net.Uri): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        if (Build.VERSION.SDK_INT >= 28) {
            android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val k = max(1f, max(info.size.width, info.size.height) / 2048f)
                decoder.setTargetSize((info.size.width / k).toInt(), (info.size.height / k).toInt())
                decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            context.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
    }.getOrNull()
}

private suspend fun writeCardPng(context: Context, bitmap: Bitmap): File = withContext(Dispatchers.IO) {
    File(context.cacheDir, "exports/ironlog-card-${java.util.UUID.randomUUID()}.png").apply {
        parentFile?.mkdirs(); outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

private fun shareCardFile(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri("IronLog card", uri)
    context.startActivity(Intent.createChooser(send, "Share IronLog card"))
}

/** Saves into Pictures/IronLog through MediaStore; no storage permission on Android 10+. */
private suspend fun saveCardToPhotos(context: Context, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 29) return@withContext false
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "IronLog-${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/IronLog")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
    try {
        resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: error("no stream")
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        true
    } catch (failure: Exception) { resolver.delete(uri, null, null); false }
}

@Composable
private fun Checkerboard(modifier: Modifier) {
    Canvas(modifier) {
        val cell = 12.dp.toPx(); var y = 0f; var row = 0
        drawRect(Color(0xFFE9E9EC))
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else cell
            while (x < size.width) { drawRect(Color(0xFFC9CAD0), Offset(x, y), Size(cell, cell)); x += cell * 2 }
            y += cell; row++
        }
    }
}

private const val ROUTE_SPACE = 1000f

/**
 * Strava-style share studio: a card (9:16, 4:5, 1:1) built from movable layers over a chosen background,
 * exported as PNG (transparent when "Clear"). Endpoints are hidden by default with the GPX redactor.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CardioShareStudio(source: ShareCardSource, onDismiss: () -> Unit) {
    val c = useTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeRoute = rememberCardioRouteColor()
    val mapLayer = rememberCardioMapLayer()
    val mapDark = rememberCardioMapDark()

    var aspect by rememberSaveable { mutableStateOf(ShareAspect.STORY) }
    var background by rememberSaveable { mutableStateOf(if (source.points.isEmpty()) ShareBackground.DARK else ShareBackground.CLEAR) }
    val placements = remember { mutableStateMapOf<ShareLayer, Placement>().apply { putAll(templatePlacements(ShareTemplate.CLASSIC)) } }
    var selected by remember { mutableStateOf<ShareLayer?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var hideEndpoints by rememberSaveable { mutableStateOf(true) }
    var routeColor by remember { mutableStateOf<Color?>(null) }      // null = app theme / saved route colour
    var routeWidth by rememberSaveable { mutableFloatStateOf(5f) }
    var glow by rememberSaveable { mutableStateOf(true) }
    var markers by rememberSaveable { mutableStateOf(false) }
    var statsStyle by rememberSaveable { mutableStateOf(StatsStyle.STACKED) }
    val stats = remember {
        mutableStateListOf<ShareStat>().apply {
            add(ShareStat.DISTANCE); add(if (source.sport.usesPace) ShareStat.PACE else ShareStat.SPEED); add(ShareStat.TIME)
            if (source.metrics.elevationGainMeters != null) add(ShareStat.ELEVATION)
        }
    }
    var textColorPick by remember { mutableStateOf<Color?>(null) }  // null = automatic contrast
    var monoLogo by rememberSaveable { mutableStateOf(false) }
    var shadow by rememberSaveable { mutableStateOf(true) }
    var title by rememberSaveable { mutableStateOf(source.title) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var sticker by remember { mutableStateOf<Bitmap?>(null) }
    var photoFrame by remember { mutableStateOf(Placement(0f, 0f)) }
    var dim by rememberSaveable { mutableFloatStateOf(.25f) }
    var mapCard by remember { mutableStateOf<MapCard?>(null) }
    var mapLoading by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var canvasPx by remember { mutableStateOf(IntSize.Zero) }

    val segments = remember(source.points, hideEndpoints) { shareSegments(source.points, hideEndpoints) }
    val projected = remember(segments) { projectRoute(segments, Size(ROUTE_SPACE, ROUTE_SPACE), 30f) }
    val route = routeColor ?: themeRoute
    val textColor = textColorPick ?: if (background == ShareBackground.LIGHT) Color(0xFF111114) else Color.White
    val statItems = ShareStat.entries.filter { it in stats }.mapNotNull { stat -> shareStatValue(stat, source)?.let { stat.label to it } }
    val cardSource = source.copy(title = title.ifBlank { source.sport.displayName })

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val loaded = loadPickedBitmap(context, uri)
            if (loaded == null) message = "That image could not be opened." else { photo = loaded; photoFrame = Placement(0f, 0f); background = ShareBackground.PHOTO }
        }
    }
    val pickSticker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val loaded = loadPickedBitmap(context, uri)
            if (loaded == null) message = "That image could not be opened."
            else { sticker = loaded; placements[ShareLayer.STICKER] = (placements[ShareLayer.STICKER] ?: Placement(.28f, -.3f)).copy(visible = true); selected = ShareLayer.STICKER }
        }
    }
    LaunchedEffect(background, canvasPx, segments, mapLayer, mapDark) {
        if (background != ShareBackground.MAP || canvasPx.width == 0) return@LaunchedEffect
        mapLoading = true
        mapCard = renderMapCard(context, segments, canvasPx.width, canvasPx.height, mapLayer, mapDark)
        mapLoading = false
        if (mapCard == null) message = if (segments.isEmpty()) "No route to put on a map." else "Map could not load. Check your connection."
    }

    val graphics = rememberGraphicsLayer()
    fun export(after: suspend (Bitmap) -> Unit) {
        if (busy) return
        scope.launch {
            busy = true; exporting = true
            try {
                withFrameNanos { }; withFrameNanos { }   // let the selection outline disappear before capture
                var bitmap = graphics.toImageBitmap().asAndroidBitmap()
                if (bitmap.config == Bitmap.Config.HARDWARE) bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                if (bitmap.width < 1080) bitmap = bitmap.scale(1080, (1080f * bitmap.height / bitmap.width).toInt(), true)
                after(bitmap)
            } catch (failure: Exception) { message = "Export failed: ${failure.message}" }
            finally { exporting = false; busy = false }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    Column(Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing).testTag("share-studio")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close share card") }
            Text("Share card", color = c.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            ShareAspect.entries.forEach { option ->
                FilterChip(aspect == option, { aspect = option }, { Text(option.label) }, modifier = Modifier.padding(start = 6.dp))
            }
        }
        // Preview: the card is drawn on a 360-unit design grid scaled to fit, so the export matches what is shown.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            val fitW = min(maxWidth.value, maxHeight.value * aspect.ratio)
            val cardW = fitW.dp; val cardH = (fitW / aspect.ratio).dp
            Box(Modifier.size(cardW, cardH).clip(RoundedCornerShape(if (exporting) 0.dp else 14.dp))) {
                if (background == ShareBackground.CLEAR) Checkerboard(Modifier.matchParentSize())
                Box(Modifier.matchParentSize()
                    .onSizeChanged { canvasPx = it }
                    .drawWithContent { graphics.record { this@drawWithContent.drawContent() }; drawLayer(graphics) }
                    .testTag("share-card")) {
                    val density = LocalDensity.current
                    val design = Density(with(density) { cardW.toPx() } / 360f, 1f)
                    CompositionLocalProvider(LocalDensity provides design) {
                        CardBackground(background, photo, photoFrame, dim, mapCard, c.accent,
                            onFrame = { photoFrame = it }, onTapEmpty = { selected = null })
                        // On a map background the route is pinned to the map; elsewhere it is a free layer.
                        val pinned = background == ShareBackground.MAP && mapCard != null
                        if (pinned) mapCard?.let { card ->
                            RouteArt(card.route, card.bitmap.width.toFloat(), route, routeWidth, glow, markers, Modifier.matchParentSize())
                        } else MovableLayer(ShareLayer.ROUTE, placements, selected == ShareLayer.ROUTE, !exporting, false, { selected = ShareLayer.ROUTE }) {
                            if (projected.isEmpty()) Text("No GPS route", color = textColor.copy(alpha = .6f), fontSize = 13.sp)
                            else RouteArt(projected, ROUTE_SPACE, route, routeWidth, glow, markers, Modifier.size(280.dp))
                        }
                        MovableLayer(ShareLayer.STATS, placements, selected == ShareLayer.STATS, !exporting, false, { selected = ShareLayer.STATS }) {
                            StatsBlock(statItems, statsStyle, textColor, shadow && background != ShareBackground.LIGHT)
                        }
                        MovableLayer(ShareLayer.TITLE, placements, selected == ShareLayer.TITLE, !exporting, false, { selected = ShareLayer.TITLE }) {
                            TitleBlock(cardSource, textColor, shadow && background != ShareBackground.LIGHT)
                        }
                        MovableLayer(ShareLayer.LOGO, placements, selected == ShareLayer.LOGO, !exporting, false, { selected = ShareLayer.LOGO }) {
                            LogoMark(textColor, monoLogo)
                        }
                        sticker?.let { image ->
                            MovableLayer(ShareLayer.STICKER, placements, selected == ShareLayer.STICKER, !exporting, false, { selected = ShareLayer.STICKER }) {
                                Image(image.asImageBitmap(), "Added image", Modifier.width(130.dp), contentScale = ContentScale.Fit)
                            }
                        }
                        if (background == ShareBackground.MAP && mapCard != null) Text(MapProviderConfig.credits(mapLayer).joinToString(" · "),
                            color = Color.White.copy(alpha = .85f), fontSize = 7.sp,
                            style = TextStyle(shadow = Shadow(Color.Black, Offset(0f, 1f), 3f)),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
                    }
                }
                if (mapLoading) CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }
        // Selected layer: quick tools. Drag, pinch and twist work directly on the card.
        selected?.let { layer ->
            val p = placements[layer] ?: Placement(0f, 0f)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(layer.label, color = c.text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { placements[layer] = p.copy(rotation = p.rotation - 15f) }) { Text("⟲ 15°") }
                TextButton(onClick = { placements[layer] = p.copy(rotation = p.rotation + 15f) }) { Text("⟳ 15°") }
                TextButton(onClick = { placements[layer] = (templatePlacements(ShareTemplate.CLASSIC)[layer] ?: Placement(0f, 0f)) }) { Text("Reset") }
                TextButton(onClick = { placements[layer] = p.copy(visible = false); selected = null }) { Text("Hide") }
            }
        }
        message?.let { Text(it, color = c.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp)) }
        val tabs = listOf("Layout", "Background", "Route", "Stats", "Text")
        ScrollableTabRow(tab, containerColor = c.bg, contentColor = c.text, edgePadding = 12.dp) {
            tabs.forEachIndexed { i, name -> Tab(tab == i, { tab = i }, text = { Text(name) }) }
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (tab) {
                0 -> {
                    Text("Templates", color = c.subtext, style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShareTemplate.entries.forEach { template ->
                            AssistChip({ placements.clear(); placements.putAll(templatePlacements(template)); selected = null
                                if (template == ShareTemplate.TOP) statsStyle = StatsStyle.ROW
                                if (template == ShareTemplate.CLASSIC) statsStyle = StatsStyle.STACKED
                                if (template == ShareTemplate.MINIMAL) statsStyle = StatsStyle.MINIMAL }, { Text(template.label) })
                        }
                    }
                    Text("Layers · tap to select, eye to show or hide", color = c.subtext, style = MaterialTheme.typography.labelMedium)
                    ShareLayer.entries.filter { it != ShareLayer.STICKER || sticker != null }.forEach { layer ->
                        val p = placements[layer] ?: Placement(0f, 0f, visible = false)
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (selected == layer) c.accent.copy(alpha = .14f) else Color.Transparent)
                            .clickable { selected = layer; if (!p.visible) placements[layer] = p.copy(visible = true) }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(layer.label, color = c.text, modifier = Modifier.weight(1f))
                            IconButton(onClick = { placements[layer] = p.copy(visible = !p.visible) }) {
                                Icon(if (p.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff, if (p.visible) "Hide ${layer.label}" else "Show ${layer.label}")
                            }
                        }
                    }
                    selected?.let { layer ->
                        val p = placements[layer] ?: return@let
                        Text("Size", color = c.subtext, style = MaterialTheme.typography.labelMedium)
                        Slider(p.scale, { placements[layer] = p.copy(scale = it) }, valueRange = .25f..3f)
                        Text("Rotation ${p.rotation.toInt()}°", color = c.subtext, style = MaterialTheme.typography.labelMedium)
                        Slider(((p.rotation % 360f) + 540f) % 360f - 180f, { placements[layer] = p.copy(rotation = it) }, valueRange = -180f..180f)
                    }
                }
                1 -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShareBackground.entries.forEach { option ->
                            FilterChip(background == option, {
                                if (option == ShareBackground.PHOTO && photo == null) pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                else background = option
                            }, { Text(option.label) })
                        }
                    }
                    when (background) {
                        ShareBackground.CLEAR -> Text("Transparent PNG. Paste it over any photo or video in Instagram, like Strava stickers.", color = c.subtext, style = MaterialTheme.typography.bodySmall)
                        ShareBackground.MAP -> Text("Uses your map layer (${mapLayer.label}). A map shows where you ran, even with start and finish hidden.", color = c.subtext, style = MaterialTheme.typography.bodySmall)
                        ShareBackground.PHOTO -> Text("Drag and pinch the photo on the card to frame it.", color = c.subtext, style = MaterialTheme.typography.bodySmall)
                        else -> Unit
                    }
                    if (background == ShareBackground.PHOTO || background == ShareBackground.MAP) {
                        Text("Darken ${(dim * 100).toInt()}%", color = c.subtext, style = MaterialTheme.typography.labelMedium)
                        Slider(dim, { dim = it }, valueRange = 0f..0.7f)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(if (photo == null) "Choose photo" else "Change photo") }
                        OutlinedButton({ pickSticker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(if (sticker == null) "Add image" else "Replace image") }
                    }
                    if (sticker != null) TextButton({ sticker = null; if (selected == ShareLayer.STICKER) selected = null }) { Text("Remove added image") }
                }
                2 -> {
                    Text(if (routeColor == null) "Colour · app theme" else "Colour · ${colorToHex(route)}", color = c.subtext, style = MaterialTheme.typography.labelMedium)
                    CardioColorPicker(routeColor, { routeColor = it })
                    Text("Line width", color = c.subtext, style = MaterialTheme.typography.labelMedium)
                    Slider(routeWidth, { routeWidth = it }, valueRange = 2f..14f)
                    ShareSwitch("Glow", glow) { glow = it }
                    ShareSwitch("Start and finish dots", markers) { markers = it }
                    ShareSwitch("Hide start and finish (200 m)", hideEndpoints) { hideEndpoints = it }
                    if (!hideEndpoints) Text("The full route can reveal where you live or start.", color = c.danger, style = MaterialTheme.typography.bodySmall)
                }
                3 -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatsStyle.entries.forEach { option -> FilterChip(statsStyle == option, { statsStyle = option }, { Text(option.label) }) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShareStat.entries.filter { shareStatValue(it, source) != null }.forEach { stat ->
                            FilterChip(stat in stats, { if (stat in stats) stats.remove(stat) else stats.add(stat) }, { Text(stat.label) })
                        }
                    }
                }
                else -> {
                    OutlinedTextField(title, { if (it.length <= 60) title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(if (textColorPick == null) "Text colour · automatic" else "Text colour · ${colorToHex(textColor)}", color = c.subtext, style = MaterialTheme.typography.labelMedium)
                    CardioColorPicker(textColorPick, { textColorPick = it })
                    ShareSwitch("Text shadow", shadow) { shadow = it }
                    ShareSwitch("One-colour IronLog logo", monoLogo) { monoLogo = it }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(enabled = !busy, onClick = { export { bitmap ->
                message = if (saveCardToPhotos(context, bitmap)) "Saved to Pictures/IronLog." else "Saving needs Android 10+. Use Share, then save from there."
            } }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Save") }
            Button(enabled = !busy, onClick = { export { bitmap -> shareCardFile(context, writeCardPng(context, bitmap)) } },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("share-card-send")) { Text(if (busy) "Preparing…" else "Share") }
        }
    }
    }
}

@Composable
private fun ShareSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = useTheme().text, modifier = Modifier.weight(1f))
        IronLogSwitch(checked, onChange)
    }
}

@Composable
private fun BoxScope.CardBackground(kind: ShareBackground, photo: Bitmap?, frame: Placement, dim: Float, map: MapCard?, accent: Color,
                                     onFrame: (Placement) -> Unit, onTapEmpty: () -> Unit) {
    val latestFrame by rememberUpdatedState(frame)
    BoxWithConstraints(Modifier.matchParentSize().pointerInput(kind) {
        detectTapGestures { onTapEmpty() }
    }.then(if (kind == ShareBackground.PHOTO) Modifier.pointerInput(Unit) {
        detectTransformGestures { _, pan, zoom, _ ->
            val f = latestFrame
            onFrame(f.copy(x = f.x + pan.x / size.width, y = f.y + pan.y / size.height, scale = (f.scale * zoom).coerceIn(1f, 5f)))
        }
    } else Modifier)) {
        when (kind) {
            ShareBackground.CLEAR -> Unit
            ShareBackground.DARK -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF181B22), Color(0xFF07080A)))))
            ShareBackground.LIGHT -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFF7F4EE), Color(0xFFE9E4DA)))))
            ShareBackground.GLOW -> Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(accent.copy(alpha = .85f), Color(0xFF0B0A0C)),
                center = Offset.Unspecified, radius = Float.POSITIVE_INFINITY)))
            ShareBackground.PHOTO -> photo?.let {
                val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
                Image(it.asImageBitmap(), "Background photo", Modifier.fillMaxSize().graphicsLayer {
                    scaleX = frame.scale; scaleY = frame.scale; translationX = frame.x * w; translationY = frame.y * h
                }, contentScale = ContentScale.Crop)
            } ?: Box(Modifier.fillMaxSize().background(Color(0xFF15171C)))
            ShareBackground.MAP -> map?.let { Image(it.bitmap.asImageBitmap(), "Route map", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                ?: Box(Modifier.fillMaxSize().background(Color(0xFF15171C)))
        }
        if ((kind == ShareBackground.PHOTO || kind == ShareBackground.MAP) && dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
    }
}
