package com.ironlog.app.ui.components.map

import androidx.compose.ui.platform.LocalDensity
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Layers
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.tile.TileOperation
import kotlinx.coroutines.ensureActive

/** Rendering observes caller-owned samples; it never requests location or controls recording. */
@Composable
fun CardioRouteMap(
    segments: List<List<MapCoordinate>>,
    modifier: Modifier = Modifier,
    currentPosition: MapCoordinate? = null,
    accuracyMeters: Double? = null,
    dark: Boolean = false,
    initiallyFollowPosition: Boolean = false,
    showRouteEndpoints: Boolean = true,
    splitMarkers: List<MapCoordinate> = emptyList(),
    currentPositionFresh: Boolean = false,
    dashboard: Boolean = false,
    cameraPadding: PaddingValues = PaddingValues(48.dp),
    reloadRequest: Int = 0,
    liveSample: com.ironlog.app.domain.cardio.CardioRouteSample? = null,
) {
    val validPosition = currentPosition?.takeIf { it.valid }
    val current = validPosition != null && currentPositionFresh
    val displayPosition = rememberSmoothMapPosition(validPosition, current)
    val facing = rememberTravelHeading(liveSample, current)
    val locationDescription = when {
        validPosition == null -> null
        current -> "Current location"
        else -> "Last known location · waiting for a fresh GPS fix"
    }
    var zoom by remember { mutableDoubleStateOf(0.0) }
    val routeBudget = displayRouteBudget(zoom, !dashboard && currentPosition == null)
    var geometry by remember(segments, showRouteEndpoints) { mutableStateOf<RouteMapLayers.Geometry?>(null) }
    LaunchedEffect(segments, showRouteEndpoints, splitMarkers, routeBudget) {
        geometry = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val display = reduceDisplayRoute(segments, routeBudget) { ensureActive() }
            RouteMapLayers.prepare(display, showRouteEndpoints, splitMarkers)
        }
    }
    var retry by remember { mutableIntStateOf(0) }
    var following by rememberSaveable { mutableStateOf(initiallyFollowPosition) }
    var fitRequest by remember { mutableIntStateOf(0) }
    var followRequest by remember { mutableIntStateOf(0) }
    // Perspective camera only; recorded evidence and metrics are unaffected. Terrain lives in Replay.
    var tilted by rememberSaveable { mutableStateOf(false) }
    // Owner-picked layer (Standard/Light/Dark/Terrain/Satellite) and route colour; both persisted settings.
    val mapSettings = remember { com.ironlog.app.data.repository.SettingsRepository() }
    val layerName by remember { mapSettings.observeCardioMapTheme() }.collectAsStateWithLifecycle("AUTO")
    val layer = CardioMapLayer.entries.firstOrNull { it.name == layerName } ?: CardioMapLayer.AUTO
    val tilesDark = layer.darkTiles(dark)
    val storedRouteHex by remember { mapSettings.observeCardioRouteColor() }.collectAsStateWithLifecycle(null)
    val routeHex = storedRouteHex ?: com.ironlog.app.ui.screens.cardio.colorToHex(com.ironlog.app.ui.context.useTheme().accent)
    var layersSheet by rememberSaveable { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()
    // Bundle contains SDK camera/view state, never recorded activity data.
    val savedMapState = rememberSaveable { Bundle() }
    key(tilesDark, layer, retry, reloadRequest, showRouteEndpoints) {
        var installedRouteHex by remember { mutableStateOf<String?>(null) }
        val context = LocalContext.current
        val density = LocalDensity.current.density
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var readyStyle by remember { mutableStateOf<Style?>(null) }
        var failure by remember { mutableStateOf<String?>(null) }
        var fineTerrainFailed by remember { mutableStateOf(false) }
        val latestFollowing = rememberUpdatedState(following)
        var lastFitRequest by remember { mutableIntStateOf(if (savedMapState.isEmpty) -1 else fitRequest) }
        // A restored viewport remains authoritative until a new position or explicit Follow.
        var lastFollowedCameraKey by remember {
            mutableStateOf(if (!savedMapState.isEmpty && current) validPosition to followRequest else null)
        }
        var disposed by remember { mutableStateOf(false) }
        val view = remember(context) {
            MapLibre.getInstance(context.applicationContext)
            object : MapView(context, org.maplibre.android.maps.MapLibreMapOptions.createFromAttributes(context).textureMode(true)) {
                override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
                    when (event.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> parent?.requestDisallowInterceptTouchEvent(true)
                        android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    return super.dispatchTouchEvent(event)
                }
            }.apply { onCreate(savedMapState) }
        }
        var installedGeometry by remember { mutableStateOf<RouteMapLayers.Geometry?>(null) }
        var facingState by remember { mutableStateOf<Triple<MapCoordinate?, Double?, Boolean>?>(null) }
        var positionState by remember { mutableStateOf<Triple<MapCoordinate?, Double?, Boolean>?>(null) }
        var map by remember { mutableStateOf<MapLibreMap?>(null) }
        var installedPadding by remember { mutableStateOf<List<Int>?>(null) }
        DisposableEffect(view, lifecycle) {
            var started = false
            var resumed = false
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> if (!started) { view.onStart(); started = true }
                    Lifecycle.Event.ON_RESUME -> if (!resumed) { view.onResume(); resumed = true }
                    Lifecycle.Event.ON_PAUSE -> if (resumed) { view.onPause(); resumed = false }
                    Lifecycle.Event.ON_STOP -> if (started) { view.onSaveInstanceState(savedMapState); view.onStop(); started = false }
                    else -> Unit
                }
            }
            val callbacks = object : ComponentCallbacks2 {
                override fun onConfigurationChanged(newConfig: Configuration) = Unit
                override fun onLowMemory() { if (!disposed) view.onLowMemory() }
                // Forward all memory pressure, including the legacy foreground trim callbacks.
                override fun onTrimMemory(level: Int) = onLowMemory()
            }
            context.applicationContext.registerComponentCallbacks(callbacks)
            val failListener = MapView.OnDidFailLoadingMapListener {
                if (!disposed) failure = "Map unavailable. Check your connection and retry."
            }
            val tileListener = MapView.OnTileActionListener { operation, _, _, _, _, _, sourceId ->
                if (!disposed && operation == TileOperation.Error) {
                    if (sourceId == "ironlog-dem") fineTerrainFailed = true
                    else failure = "Some map tiles are unavailable. Recording continues."
                }
            }
            view.addOnDidFailLoadingMapListener(failListener)
            view.addOnTileActionListener(tileListener)
            lifecycle.addObserver(observer)
            view.getMapAsync { loadedMap ->
                if (!disposed) {
                    map = loadedMap
                    loadedMap.uiSettings.apply {
                        val showProviderControls = !dashboard
                        isAttributionEnabled = showProviderControls
                        isLogoEnabled = showProviderControls
                        attributionGravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
                        setAttributionTintColor(if (tilesDark) android.graphics.Color.WHITE else android.graphics.Color.BLACK)
                    }
                    loadedMap.addOnCameraIdleListener {
                        if (!disposed) zoom = loadedMap.cameraPosition.zoom
                        // Follow moves on each interpolated frame. Persist automatic camera state at lifecycle boundaries.
                        if (!disposed && !latestFollowing.value) view.onSaveInstanceState(savedMapState)
                    }
                    loadedMap.addOnCameraMoveStartedListener { reason ->
                        if (!disposed && reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE && latestFollowing.value)
                            following = false
                    }
                    val builder = if (layer == CardioMapLayer.SATELLITE) Style.Builder().fromJson(MapProviderConfig.satelliteStyleJson())
                        else Style.Builder().fromUri(MapProviderConfig.styleUrl(tilesDark))
                    loadedMap.setStyle(builder) { style ->
                        if (!disposed) {
                            if (layer == CardioMapLayer.TERRAIN) RouteMapLayers.installTerrain(style, tilesDark)
                            RouteMapLayers.install(style, tilesDark, routeHex)
                            installedRouteHex = routeHex
                            if (tilted) loadedMap.moveCamera(CameraUpdateFactory.tiltTo(60.0))
                            readyStyle = style
                        }
                    }
                }
            }
            onDispose {
                disposed = true
                view.onSaveInstanceState(savedMapState)
                lifecycle.removeObserver(observer)
                context.applicationContext.unregisterComponentCallbacks(callbacks)
                view.removeOnDidFailLoadingMapListener(failListener)
                view.removeOnTileActionListener(tileListener)
                if (resumed) view.onPause()
                if (started) view.onStop()
                view.onDestroy()
            }
        }
        LaunchedEffect(readyStyle, failure) {
            if (readyStyle == null && failure == null) {
                delay(20_000)
                if (readyStyle == null) failure = "Map is taking too long to load. Check your connection and retry."
            }
        }
        LaunchedEffect(readyStyle, fineTerrainFailed) {
            val style = readyStyle
            if (style != null && fineTerrainFailed && layer == CardioMapLayer.TERRAIN) {
                try {
                    RouteMapLayers.fallbackTerrain(style, tilesDark)
                    timber.log.Timber.i("Regional terrain detail unavailable; global elevation fallback active")
                }
                catch (error: Exception) { failure = "Terrain detail is unavailable. The standard map and recording remain available." }
            }
        }
        Column(modifier.semantics {
            contentDescription = listOfNotNull("Activity route map", locationDescription).joinToString(". ")
            stateDescription = failure ?: if (readyStyle != null) "Map ready" else "Map loading"
        }) {
          BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxSize(), update = {
                val style = readyStyle
                val loadedMap = map
                if (style != null && loadedMap != null) {
                    val direction = androidx.compose.ui.unit.LayoutDirection.Ltr
                    val left = (cameraPadding.calculateLeftPadding(direction).value * density).toInt()
                    val right = (cameraPadding.calculateRightPadding(direction).value * density).toInt()
                    val top = (cameraPadding.calculateTopPadding().value * density).toInt().coerceAtMost((view.height * .3f).toInt())
                    val bottom = (cameraPadding.calculateBottomPadding().value * density).toInt().coerceAtMost((view.height * .6f).toInt())
                    // Padding shifts the follow target into the unobscured viewport, without a refit on each tick.
                    val padding = listOf(left, top, right, bottom)
                    if (installedPadding != padding) {
                        loadedMap.moveCamera(CameraUpdateFactory.paddingTo(
                            left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble()
                        ))
                        installedPadding = padding
                        if (dashboard) {
                            loadedMap.uiSettings.setCompassMargins(0, top + (8 * density).toInt(), right, 0)
                        }
                    }
                    if (installedRouteHex != routeHex) { RouteMapLayers.setRouteColor(style, routeHex); installedRouteHex = routeHex }
                    geometry?.let { prepared ->
                        if (installedGeometry !== prepared) {
                            RouteMapLayers.updateRoute(style, prepared, installedGeometry)
                            installedGeometry = prepared
                        }
                    }
                    val nextPosition = Triple(displayPosition, accuracyMeters, current)
                    val positionChanged = positionState != nextPosition
                    if (positionChanged) {
                        RouteMapLayers.updatePosition(style, displayPosition, accuracyMeters, current)
                        positionState = nextPosition
                    }
                    val nextFacing = Triple(displayPosition, facing, current)
                    if (positionChanged || facingState != nextFacing) {
                        RouteMapLayers.updateFacing(style, displayPosition, facing, current)
                        facingState = nextFacing
                    }
                    if (following && current && displayPosition != null) {
                        val cameraKey = displayPosition to followRequest
                        if (lastFollowedCameraKey != cameraKey) {
                            loadedMap.moveCamera(CameraUpdateFactory.newLatLngZoom(
                                LatLng(displayPosition.latitude, displayPosition.longitude), loadedMap.cameraPosition.zoom.coerceIn(14.5, 16.0)))
                            lastFollowedCameraKey = cameraKey
                        }
                        // A later freshness expiry must not trigger the initial route fit.
                        lastFitRequest = fitRequest
                    } else if (lastFitRequest != fitRequest) {
                        // With no route yet, a last-known position may centre the map once; it is display-only.
                        val points = segments.flatten().filter { it.valid }.ifEmpty { listOfNotNull(validPosition) }
                        RouteMapGeometry.fitBounds(points)?.let { bounds ->
                            if (bounds.north == bounds.south && bounds.east == bounds.west) {
                                loadedMap.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(bounds.north, bounds.west), 15.0))
                            } else {
                                loadedMap.moveCamera(CameraUpdateFactory.newLatLngBounds(
                                    LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west),
                                    0))
                            }
                            lastFitRequest = fitRequest
                        }
                    }
                }
            })
            // Keep controls in the actual gap between the dashboard's top and bottom chrome.
            // A tall stack can cross the menu/status bar in landscape; use one compact row there.
            val controlCount = 2 + (if (segments.any { it.isNotEmpty() }) 1 else 0) + (if (validPosition != null) 1 else 0)
            val controlTop = cameraPadding.calculateTopPadding()
            val controlBottom = (cameraPadding.calculateBottomPadding() - 8.dp).coerceAtLeast(8.dp)
            val horizontalControls = dashboard && maxHeight - controlTop - controlBottom <
                (controlCount * 48 + (controlCount - 1) * 8).dp
            val controlModifier = Modifier.align(if (dashboard && !horizontalControls) Alignment.BottomEnd else Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(end = if (dashboard) 12.dp else 8.dp,
                    top = if (horizontalControls) controlTop else 0.dp,
                    bottom = if (dashboard && !horizontalControls) controlBottom else 0.dp)
                .testTag("route-map-controls")
            val mapControls: @Composable () -> Unit = {
                if(dashboard) {
                    val mapControl = com.ironlog.app.ui.context.useTheme()
                    // Strava-style layers button heads the stack: Standard, Light, Dark, Terrain, Satellite + route colour.
                    Surface(shape = androidx.compose.foundation.shape.CircleShape,
                        color = mapControl.card.copy(alpha = .94f), contentColor = mapControl.text,
                        border = androidx.compose.foundation.BorderStroke(1.dp, mapControl.cardBorder)) {
                        IconButton(onClick = { layersSheet = true }, modifier = Modifier.testTag("map-layers-button")
                            .semantics { stateDescription = "${layer.label} map" }) { Icon(Icons.Default.Layers, "Map layers") }
                    }
                    if(segments.any { it.isNotEmpty() }) Surface(shape = androidx.compose.foundation.shape.CircleShape,
                        color = mapControl.card.copy(alpha = .94f), contentColor = mapControl.text,
                        border = androidx.compose.foundation.BorderStroke(1.dp, mapControl.cardBorder)) {
                        IconButton(onClick = { following = false; fitRequest++ }) { Icon(Icons.Default.CenterFocusStrong, "Fit route") }
                    }
                    if(validPosition != null) Surface(shape = androidx.compose.foundation.shape.CircleShape,
                        color = mapControl.card.copy(alpha = .94f), contentColor = mapControl.text,
                        border = androidx.compose.foundation.BorderStroke(1.dp, mapControl.cardBorder)) {
                        IconButton(onClick = { following = !following; if(following) followRequest++ }, enabled = following || current,
                            modifier = Modifier.semantics { stateDescription = if(following) "Following location" else "Exploring map" }) { Icon(Icons.Default.MyLocation, "Follow location") }
                    }
                    Surface(shape = androidx.compose.foundation.shape.CircleShape,
                        color = mapControl.card.copy(alpha = .94f), contentColor = mapControl.text,
                        border = androidx.compose.foundation.BorderStroke(1.dp, mapControl.cardBorder)) {
                        IconButton(onClick = {
                            tilted = !tilted
                            map?.animateCamera(CameraUpdateFactory.tiltTo(if (tilted) 60.0 else 0.0), 350)
                        }, modifier = Modifier.semantics { stateDescription = if (tilted) "Tilted view with 3D buildings; terrain is in Replay" else "Flat map" }) {
                            Text(if (tilted) "2D" else "3D", style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.semantics { contentDescription = if (tilted) "Switch to flat 2D map" else "Tilt map to show 3D buildings" })
                        }
                    }
                } else {
                FilledTonalButton(onClick = { following = false; fitRequest++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Fit route") }
                if (validPosition != null) FilledTonalButton(onClick = {
                    following = !following
                    if (following) followRequest++
                }, enabled = following || current, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (following) "Explore" else "Follow")
                }
            }
            }
            if (horizontalControls) Row(controlModifier, horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) { mapControls() }
            else Column(controlModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) { mapControls() }
            if (layersSheet) CardioMapLayersSheet(layer, storedRouteHex,
                onLayer = { picked -> settingsScope.launch { mapSettings.setCardioMapTheme(picked.name) } },
                onRouteColor = { hex -> settingsScope.launch { mapSettings.setCardioRouteColor(hex) } },
                onDismiss = { layersSheet = false })
            if (readyStyle == null && failure == null) Surface(Modifier.align(Alignment.Center), shape = MaterialTheme.shapes.medium) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp)); Text("Loading map…")
                }
            }
            failure?.let { message ->
                Surface(Modifier.align(Alignment.TopStart).padding(top = if(dashboard) cameraPadding.calculateTopPadding() else 64.dp, start = 8.dp, end = 8.dp), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.heightIn(max = 140.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
                        Text(message)
                        TextButton(onClick = { retry++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Retry map") }
                    }
                }
            }
          }
            // Credits take their own measured space, so large text never covers the route.
            if (!dashboard) Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
                Column {
                    locationDescription?.let { Text(it, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(4.dp)) }
                    Text(MapProviderConfig.attribution, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(4.dp))
                }
            }
        }
    }
}
