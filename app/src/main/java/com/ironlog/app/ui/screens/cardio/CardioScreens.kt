package com.ironlog.app.ui.screens.cardio

import androidx.core.net.toUri
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.core.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ironlog.app.data.export.CardioGpxExporter
import com.ironlog.app.data.export.RoutePrivacyChoice
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.*
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.components.IronLogSwitch
import com.ironlog.app.ui.components.map.CardioRouteMap
import com.ironlog.app.ui.components.map.MapCoordinate
import com.ironlog.app.ui.components.map.MapLocationFreshness
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import com.ironlog.app.services.location.CardioRecordingService
import com.ironlog.app.services.location.cardioServiceErrorForSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

private data class CardioScreenData(
    val session: CardioSession? = null,
    val saved: CardioSavedActivity? = null,
    val points: List<CardioTrackPoint> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

@Composable
private fun rememberCardioData(uid: String, refresh: Int): State<CardioScreenData> = produceState(CardioScreenData(), uid, refresh) {
    val repository = CardioRepository()
    try {
        observeEntityChanges({ ObjectBox.store }, CardioSessionEntity::class.java, CardioTrackPointEntity::class.java).collectLatest {
            value = CardioScreenData(repository.getSession(uid), repository.activity(uid), repository.points(uid), loading = false)
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (failure: Exception) { value = value.copy(loading = false, error = failure.message ?: "Activity could not load") }
}

/** Display/export copies only; recorder evidence remains untouched in persistence. */
@Composable
private fun rememberRecordingPoints(session: CardioSession?, points: List<CardioTrackPoint>): State<List<CardioTrackPoint>> =
    produceState<List<CardioTrackPoint>>(emptyList(), points, session?.events, session?.startedAt, session?.endedAt) {
        val snapshot = session
        value = if (snapshot == null) emptyList() else withContext(Dispatchers.Default) {
            CardioMetricsEngine.recordingPoints(snapshot, points)
        }
    }

private fun clock(context: android.content.Context) = CardioClock(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
    Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0))

internal fun cardioRouteSegments(points: List<CardioTrackPoint>): List<List<MapCoordinate>> = buildList {
    var line = mutableListOf<MapCoordinate>()
    var segment: Int? = null
    fun flush() { if (line.isNotEmpty()) add(line.toList()); line = mutableListOf() }
    points.forEach { point ->
        val coordinate = MapCoordinate(point.sample.latitude, point.sample.longitude)
        if (point.quality != CardioPointQuality.ACCEPTED || !coordinate.valid) { flush(); segment = null }
        else {
            if (segment != point.segmentIndex) flush()
            segment = point.segmentIndex
            line += coordinate
        }
    }
    flush()
}

internal fun cardioTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        else String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
}

internal fun cardioDistance(meters: Double, unit: CardioDistanceUnit): String =
    String.format(Locale.US, "%.2f %s", meters / unit.meters, if (unit == CardioDistanceUnit.KILOMETERS) "km" else "mi")

internal fun paceLabel(seconds: Double?, unit: CardioDistanceUnit): String =
    seconds?.takeIf { it.isFinite() && it > 0 }?.let { "${cardioTime((it * 1000).toLong())} /${if (unit == CardioDistanceUnit.KILOMETERS) "km" else "mi"}" } ?: "—"

@Composable
private fun rememberLastKnownLocation(enabled: Boolean): MapCoordinate? {
    val context = LocalContext.current
    var position by remember { mutableStateOf<MapCoordinate?>(null) }
    DisposableEffect(enabled) {
        var active = true
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (enabled && granted) runCatching {
            @android.annotation.SuppressLint("MissingPermission")
            val task = com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(context).lastLocation
            task.addOnSuccessListener { location ->
                if (active && location != null) MapCoordinate(location.latitude, location.longitude).takeIf { it.valid }?.let { position = it }
            }
        }
        onDispose { active = false }
    }
    return position
}

@Composable
fun CardioRecordingScreen(sport: CardioSport, uid: String, onBack: () -> Unit, onSaved: (String) -> Unit,
    initiallyConfirmDiscard: Boolean = false, onResumeStrength: (() -> Unit)? = null) {
    val context = LocalContext.current
    val c = useTheme()
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val service by CardioRecordingService.state.collectAsStateWithLifecycle()
    val ownService = service.takeIf { it.ownerUid == uid }
    val liveRoute = if (ownService != null) CardioRecordingService.route.collectAsStateWithLifecycle().value else null
    val attachedRoute = liveRoute.takeIf { it?.session?.sessionUid == uid }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val detachedRoute by produceState<CardioRecordingRoute?>(null, lifecycle, uid, ownService != null, refresh) {
        if (ownService == null) try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                CardioRepository().observeRecordingRoute(uid).collect { value = it }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { value = (value ?: CardioRecordingRoute()).copy(error = failure.message ?: "Activity could not load") }
    }
    val data = attachedRoute ?: detachedRoute
    var error by remember { mutableStateOf<String?>(null) }
    var unfinishedStrength by remember { mutableStateOf<List<UnfinishedStrengthSession>>(emptyList()) }
    var reviewingStrength by rememberSaveable(uid) { mutableStateOf(false) }
    var recoveringStrength by remember { mutableStateOf(false) }
    LaunchedEffect(uid, service.error) {
        try { unfinishedStrength = WorkoutRepository().unfinishedStrengthSessions() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = "Could not check unfinished workouts. ${failure.message.orEmpty()}" }
    }
    var confirmDiscard by rememberSaveable(uid) { mutableStateOf(initiallyConfirmDiscard) }
    var discarding by remember(uid) { mutableStateOf(false) }
    LaunchedEffect(initiallyConfirmDiscard) { if (initiallyConfirmDiscard) confirmDiscard = true }
    val settings = remember { SettingsRepository() }
    val unit by remember { settings.observeCardioDistanceUnit() }.collectAsStateWithLifecycle(CardioDistanceUnit.KILOMETERS)
    var now by remember { mutableStateOf(clock(context)) }
    var deliveredSaved by rememberSaveable(uid) { mutableStateOf(false) }
    LaunchedEffect(uid) { while (true) { now = clock(context); delay(1000) } }
    var leaving by remember(uid) { mutableStateOf(false) }
    fun prepare() {
        if (leaving || discarding) return
        val result = CardioRecordingService.prepare(context, sport, uid)
        error = when (result) {
            CardioStartBlocker.NONE -> null
            CardioStartBlocker.APP_NOT_VISIBLE -> "Return to IronLog, then enable GPS."
            CardioStartBlocker.LOCATION_PERMISSION_REQUIRED -> "Allow location access to record an outdoor activity."
            CardioStartBlocker.PRECISE_LOCATION_REQUIRED -> "Choose precise location in Android permissions for a usable route."
            CardioStartBlocker.LOCATION_SERVICES_DISABLED -> "Turn on your phone’s location services, then retry."
            CardioStartBlocker.LOCATION_PROVIDER_UNAVAILABLE -> "Location recording is unavailable. Check Google Play services and try again."
        }
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { prepare() }
    fun requestGps() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) prepare()
        else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    // A saved recording always requires an explicit reconnect. New runs start looking for GPS immediately.
    var autoPrepared by rememberSaveable(uid) { mutableStateOf(false) }
    LaunchedEffect(uid, data != null) {
        if (autoPrepared || data == null || data.error != null || confirmDiscard) return@LaunchedEffect
        val existing = data.session
        if (existing != null && existing.status != CardioStatus.PREPARING) return@LaunchedEffect
        if (CardioRecordingService.state.value.ownerUid == uid) return@LaunchedEffect
        autoPrepared = true
        requestGps()
    }
    // Display-only: the last known position centres the map instantly. It is never recorded and
    // never enables Start; the recorder still requires its own fresh, accurate fix.
    val lastKnown = rememberLastKnownLocation(enabled = data?.session?.startedAt == null)
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun action(type: CardioCommandType) {
        error = if (CardioRecordingService.sendAction(context, uid, type)) null
            else "Recording is not attached. Enable GPS to recover this session, then retry."
    }
    LaunchedEffect(ownService?.savedUid, data?.saved?.session?.sessionUid) {
        (data?.saved?.session?.sessionUid ?: ownService?.savedUid)?.takeIf { it == uid && !deliveredSaved }?.let {
            deliveredSaved = true
            com.ironlog.app.widget.WidgetUpdateWorker.enqueueOneTime(context)
            onSaved(it)
        }
    }
    LaunchedEffect(ownService?.status) {
        if (ownService?.status == CardioStatus.DISCARDED && !leaving) onBack()
    }
    val session = data?.session
    val status = ownService?.status ?: session?.status ?: CardioStatus.PREPARING
    val routePoints = data?.points.orEmpty()
    val analysis = data?.analysis ?: CardioRouteAnalysis()
    val metrics = session?.let { CardioMetricsEngine.metricsAt(it, analysis,
        if (ownService != null && status != CardioStatus.INTERRUPTED) now else it.lastDurableCheckpoint ?: now) }
        ?: CardioMetrics(0.0, 0, 0)
    val splitMarkers = remember(analysis, unit) {
        (if (unit == CardioDistanceUnit.KILOMETERS) analysis.kilometerBoundaries else analysis.mileBoundaries)
            .map { MapCoordinate(it.latitude, it.longitude) }
    }
    val voiceEnabled by remember { settings.observeCardioVoiceEnabled() }.collectAsStateWithLifecycle(false)
    val dashboardStatus = when {
            ownService == null && session != null -> "Session saved · enable GPS to recover"
            ownService?.busy == true -> "Acquiring GPS…"
            status == CardioStatus.PREPARING && ownService?.fixReady == true -> "GPS ready · start when you are ready"
            status == CardioStatus.PREPARING && ownService != null -> "Waiting for a usable GPS fix…"
            status == CardioStatus.PREPARING -> "Prepare GPS before starting"
            status == CardioStatus.AUTOPAUSED -> "Route paused · timer continues. Move to resume route tracking."
            status == CardioStatus.RECORDING && (ownService?.availability == false || !MapLocationFreshness.isCurrent(ownService?.latestLocation?.clock, now)) -> "Recording · waiting for GPS"
            else -> status.name.lowercase().replaceFirstChar { it.uppercase() }
    }
    val dashboardError = error ?: cardioServiceErrorForSession(service, uid) ?: data?.error
    fun leaveRecording() {
        if (leaving) return
        leaving = true
        if (status != CardioStatus.PREPARING) onBack()
        else if (CardioRecordingService.state.value.let { it.pendingOwnerUid == uid || it.ownerUid == uid }) {
            if (CardioRecordingService.cancelPreparation(context, uid)) onBack()
            else {
                leaving = false
                error = "Could not stop GPS preparation. Tap Back to retry."
            }
        } else if (session == null) onBack()
        else scope.launch {
            try {
                CardioRepository().cancelPreparation(CardioCommand(uid, UUID.randomUUID().toString(), CardioCommandType.DISCARD, clock(context)))
                onBack()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { leaving = false; error = failure.message }
        }
    }
    BackHandler(enabled = !confirmDiscard) { leaveRecording() }
    val gpsNeedsHelp = if (ownService == null) {
        data != null && service.pendingOwnerUid != uid && status != CardioStatus.COMPLETED && status != CardioStatus.DISCARDED
    } else ownService.latestLocation == null && dashboardError != null &&
        status in setOf(CardioStatus.PREPARING, CardioStatus.INTERRUPTED)
    val liveSpeed = analysis.liveSpeedMetersPerSecond.takeIf {
        status == CardioStatus.RECORDING && analysis.evidenceEnd?.let { end ->
            end.bootCount == now.bootCount && now.elapsedRealtimeMs - end.elapsedRealtimeMs in 0..CardioMetricsEngine.LIVE_WINDOW_MS
        } == true
    }
    val currentMetric = if (sport.usesPace) "Pace ${paceLabel(liveSpeed?.takeIf { it > 0 }?.let { unit.meters / it }, unit)}"
        else liveSpeed?.let { String.format(Locale.US, "Speed %.1f %s", it * 3600 / unit.meters, if (unit == CardioDistanceUnit.KILOMETERS) "km/h" else "mph") } ?: "Speed —"
    val headlineState = when {
        ownService == null && session != null -> "NOT ATTACHED"
        status == CardioStatus.PREPARING && ownService?.fixReady == true -> "GPS READY"
        status == CardioStatus.PREPARING -> "FINDING GPS"
        status == CardioStatus.AUTOPAUSED -> "AUTO-PAUSED"
        else -> status.name.replace('_', ' ')
    }
    CardioMapDashboard(
        title = sport.displayName,
        headlineLabel = "${sport.displayName.uppercase()} · $headlineState",
        headlineValue = cardioTime(metrics.activeDurationMs),
        statLines = listOfNotNull(
            if (sport.usesPace) liveSpeed?.let { String.format(Locale.US, "Speed %.1f %s", it * 3600 / unit.meters, if (unit == CardioDistanceUnit.KILOMETERS) "km/h" else "mph") } else null,
            listOfNotNull(
                ownService?.latestLocation?.altitudeMeters?.takeIf { it.isFinite() }?.let { "Elevation ${cardioElevationText(it, unit)}" },
                metrics.elevationGainMeters?.let { "Gain +${cardioElevationText(it, unit)}" },
            ).joinToString(" · ").ifBlank { null },
        ),
        idle = status == CardioStatus.PREPARING && session?.startedAt == null,
        distance = cardioDistance(metrics.distanceMeters, unit),
        summary = "Time ${cardioTime(metrics.activeDurationMs)} · $currentMetric",
        status = dashboardError ?: if (session == null && unfinishedStrength.isNotEmpty()) "Review unfinished strength workouts in Details" else dashboardStatus,
        onBack = ::leaveRecording,
        map = { padding, retry ->
            CardioRouteMap(segments = remember(routePoints) { cardioRouteSegments(routePoints) },
                currentPosition = ownService?.latestLocation?.let { MapCoordinate(it.latitude, it.longitude) } ?: lastKnown,
                accuracyMeters = ownService?.latestLocation?.accuracyMeters, dark = c.bg.luminance() < 0.5f,
                currentPositionFresh = MapLocationFreshness.isCurrent(ownService?.latestLocation?.clock, now),
                initiallyFollowPosition = true, splitMarkers = splitMarkers, modifier = Modifier.fillMaxSize(),
                dashboard = true, cameraPadding = padding, reloadRequest = retry, liveSample = ownService?.latestLocation)
        }, actions = {
        CardioRecordingActions(sport, status, attached = ownService != null,
            floating = true, fixReady = ownService?.fixReady == true, busy = ownService?.busy == true,
            hasStarted = session?.startedAt != null, onAction = { command ->
                action(command)
                if (command == CardioCommandType.START && android.os.Build.VERSION.SDK_INT >= 33)
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            })
        // Only when GPS is genuinely unavailable; a ready fix needs no retry control on the map.
        if (gpsNeedsHelp) {
            TextButton(onClick = ::requestGps,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("Enable GPS / retry") }
        }
        }, overview = {
        CardioMetricCard(metrics, sport, unit)
        ownService?.latestLocation?.let { fix ->
            if (fix.accuracyMeters.isFinite()) Text(String.format(Locale.US, "GPS accuracy ±%.0f m", fix.accuracyMeters),
                color = c.subtext, style = MaterialTheme.typography.bodySmall)
        }
        }, options = {
        dashboardError?.let { Text(it, color = c.danger) }
        if (session == null && unfinishedStrength.isNotEmpty()) {
            Text("${unfinishedStrength.size} unfinished strength workout(s). Review them before starting cardio.", color = c.subtext)
            OutlinedButton(onClick = { reviewingStrength = true }) { Text("Review unfinished workouts") }
        }
        Text("Distance units", color = c.text, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterChip(unit == CardioDistanceUnit.KILOMETERS, { scope.launch { settings.setCardioDistanceUnit(CardioDistanceUnit.KILOMETERS) } }, label = { Text("km") })
            FilterChip(unit == CardioDistanceUnit.MILES, { scope.launch { settings.setCardioDistanceUnit(CardioDistanceUnit.MILES) } }, label = { Text("miles") })
        }
        HorizontalDivider(color = c.cardBorder)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Offline voice coach", color = c.subtext)
            IronLogSwitch(checked = voiceEnabled, onCheckedChange = { enabled -> scope.launch { settings.setCardioVoiceEnabled(enabled) } },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "Offline voice coach" })
        }
        Text(when (ownService?.voiceAvailability) {
            com.ironlog.app.services.CardioVoiceAvailability.INITIALIZING -> "Preparing offline voice…"
            com.ironlog.app.services.CardioVoiceAvailability.AVAILABLE -> "Offline voice ready · split and automatic pause announcements"
            com.ironlog.app.services.CardioVoiceAvailability.UNAVAILABLE -> "Offline voice unavailable · install an offline English voice in Android speech settings."
            else -> "Announces splits and automatic pauses when an offline voice is installed."
        }, color = c.muted, fontSize = 13.sp)
        HorizontalDivider(color = c.cardBorder)
        Text("Recording & recovery", color = c.text, style = MaterialTheme.typography.titleSmall)
        if (gpsNeedsHelp) {
            OutlinedButton(onClick = ::requestGps, modifier = Modifier.fillMaxWidth()) { Text("Enable GPS / retry") }
            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }) { Text("Location permission settings") }
            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text("Phone location settings") }
        }
        if (session != null) TextButton(onClick = { confirmDiscard = true }, modifier = Modifier.fillMaxWidth()) { Text("Discard activity") }
        if (ownService == null && data?.error != null) TextButton(onClick = { refresh++ }) { Text("Reload activity") }
        Text("Keep the location notification active for screen-off recording. Missing GPS creates route gaps; pausing does not count movement.", color = c.muted, fontSize = 13.sp)
        })
    if (reviewingStrength) AlertDialog(
        onDismissRequest = { if (!recoveringStrength) reviewingStrength = false },
        title = { Text("Unfinished strength workouts") },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Your sets are kept. Resume a workout to review it before choosing whether to finish or discard it.")
            unfinishedStrength.forEach { workout ->
                val date = workout.startedAt.takeIf { it > 0 }?.let {
                    java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
                } ?: "Date unavailable"
                Text("${workout.name} · $date · ${workout.exerciseCount} stored exercises · ${workout.setCount} saved sets")
                if (onResumeStrength != null) OutlinedButton(enabled = !recoveringStrength, onClick = {
                    recoveringStrength = true
                    scope.launch {
                        try {
                            WorkoutRepository().resumeUnfinishedStrength(workout.uid)
                            reviewingStrength = false
                            onResumeStrength()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { error = failure.message; reviewingStrength = false }
                        finally { recoveringStrength = false }
                    }
                }) { Text("Resume ${workout.name}") }
            }
        } },
        confirmButton = { TextButton(enabled = !recoveringStrength, onClick = { reviewingStrength = false }) { Text("Keep all workouts") } },
    )
    if (confirmDiscard && status !in setOf(CardioStatus.COMPLETED, CardioStatus.DISCARDED)) {
        val attaching = service.pendingOwnerUid == uid
        AlertDialog(
            onDismissRequest = { if (!discarding) confirmDiscard = false },
            title = { Text("Discard this activity?") },
            text = { Text(if (attaching) "Wait for the recorder to reconnect before discarding."
                else "This activity will not appear in your history. This cannot be undone.") },
            confirmButton = {
                TextButton(enabled = !attaching && !discarding && (session != null || ownService != null), onClick = {
                    val current = CardioRecordingService.state.value
                    if (current.pendingOwnerUid == uid) return@TextButton
                    if (current.ownerUid == uid) {
                        confirmDiscard = false
                        if (current.status !in setOf(CardioStatus.COMPLETED, CardioStatus.DISCARDED)) action(CardioCommandType.DISCARD)
                    } else {
                        discarding = true
                        scope.launch {
                            try {
                                // Keep the terminal session ID so an overlapping prepare cannot recreate it.
                                val command = CardioCommand(uid, UUID.randomUUID().toString(), CardioCommandType.DISCARD, clock(context))
                                when (CardioRepository().command(command)?.status) {
                                    CardioStatus.DISCARDED, null -> onBack()
                                    CardioStatus.COMPLETED -> Unit
                                    else -> error = "Could not discard activity. Try again."
                                }
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { error = failure.message ?: "Could not discard activity. Try again." }
                            finally { discarding = false; confirmDiscard = false }
                        }
                    }
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(enabled = !discarding, onClick = { confirmDiscard = false }) { Text("Keep recording") } },
        )
    }
}

@Composable
internal fun CardioRecordingActions(sport: CardioSport, status: CardioStatus, attached: Boolean,
    fixReady: Boolean, busy: Boolean, hasStarted: Boolean, floating: Boolean = false, onAction: (CardioCommandType) -> Unit) {
    if (!attached) return
    if (floating && status == CardioStatus.PREPARING && !hasStarted) {
        CardioStartButton(sport, ready = fixReady && !busy) { onAction(CardioCommandType.START) }
        return
    }
    val controls: @Composable () -> Unit = {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 220.dp
            val sidePadding = if (compact) 8.dp else 16.dp
            val iconPadding = if (compact) PaddingValues(0.dp) else ButtonDefaults.ContentPadding
            Row(Modifier.fillMaxWidth().padding(horizontal = sidePadding, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp)) {
                val control = (if (compact) Modifier.width(48.dp) else Modifier.weight(1f)).heightIn(min = 56.dp)
                when (status) {
                    CardioStatus.PREPARING -> Button(onClick = { onAction(CardioCommandType.START) },
                        enabled = fixReady && !busy, modifier = control, contentPadding = iconPadding) {
                        Icon(Icons.Default.PlayArrow, "Start " + sport.displayName.lowercase(), modifier = Modifier.size(28.dp))
                    }
                    CardioStatus.RECORDING, CardioStatus.AUTOPAUSED -> Button(onClick = { onAction(CardioCommandType.PAUSE) },
                        enabled = !busy, modifier = control, contentPadding = iconPadding) {
                        Icon(Icons.Default.Pause, if (status == CardioStatus.AUTOPAUSED) "Pause manually" else "Pause", modifier = Modifier.size(28.dp))
                    }
                    CardioStatus.PAUSED, CardioStatus.INTERRUPTED -> Button(onClick = { onAction(CardioCommandType.RESUME) },
                        enabled = !busy, modifier = control, contentPadding = iconPadding) {
                        Icon(Icons.Default.PlayArrow, "Resume", modifier = Modifier.size(28.dp))
                    }
                    else -> Unit
                }
                if (hasStarted) OutlinedButton(onClick = { onAction(CardioCommandType.FINISH) },
                    enabled = !(busy && status == CardioStatus.FINALIZING),
                    contentPadding = if (compact) PaddingValues(horizontal = 4.dp, vertical = 8.dp) else ButtonDefaults.ContentPadding,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Finish & save") }
            }
        }
    }
    if (floating) CardioMapGlass(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { controls() } else controls()
}

/** Owner-requested cleaner start: a solid forge disc with a slow ring while ready; reduced motion keeps it still. */
@Composable
private fun CardioStartButton(sport: CardioSport, ready: Boolean, onStart: () -> Unit) {
    val c = useTheme()
    val diameter = 72.dp
    val animate = ready && android.animation.ValueAnimator.areAnimatorsEnabled()
    val pulse = if (animate) rememberInfiniteTransition(label = "start ring").animateFloat(0f, 1f,
        infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "start ring phase").value else 0f
    Box(Modifier.padding(top = 4.dp, bottom = 8.dp).size(diameter + 28.dp), contentAlignment = Alignment.Center) {
        if (animate) Canvas(Modifier.matchParentSize()) {
            val inner = diameter.toPx() / 2
            drawCircle(c.accent.copy(alpha = .45f * (1f - pulse)), radius = inner + 14.dp.toPx() * pulse,
                style = Stroke(2.dp.toPx()))
        }
        val discColor = if (ready) c.accent else c.accent.copy(alpha = .45f).compositeOver(Color(0xFF2A2A2E))
        // Waiting state stays a solid, readable disc (muted accent); the GPS search runs as a ring around it.
        if (!ready) CircularProgressIndicator(Modifier.size(diameter + 10.dp), color = c.accent, strokeWidth = 3.dp,
            trackColor = c.accent.copy(alpha = .18f))
        Box(Modifier.size(diameter).clip(CircleShape)
            .background(discColor)
            .clickable(enabled = ready, role = androidx.compose.ui.semantics.Role.Button, onClick = onStart)
            .semantics { contentDescription = if (ready) "Start ${sport.displayName.lowercase()}" else "Start ${sport.displayName.lowercase()}, waiting for GPS" },
            contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayArrow, null, tint = contrastOn(discColor),
                modifier = Modifier.size(32.dp).testTag("cardio-start-play-mark"))
        }
    }
}


@Composable
private fun CardioMetricCard(metrics: CardioMetrics, sport: CardioSport, unit: CardioDistanceUnit) {
    val c = useTheme()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Distance", color = c.subtext, style = MaterialTheme.typography.labelMedium)
            Text(if (!sport.isOutdoor && metrics.distanceMeters == 0.0) "Not entered" else cardioDistance(metrics.distanceMeters, unit),
                color = c.text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            CardioSummaryValue("Active time", cardioTime(metrics.activeDurationMs), Modifier.weight(1f))
            CardioSummaryValue("Elapsed time", cardioTime(metrics.elapsedDurationMs), Modifier.weight(1f))
        }
        if (sport.isOutdoor || metrics.distanceMeters > 0) {
            HorizontalDivider(color = c.cardBorder)
            Text(if (sport.usesPace) "Average pace ${paceLabel(metrics.paceSecondsPerUnit(unit), unit)}"
                else String.format(Locale.US, "Average speed %.1f %s", metrics.speedPerHour(unit),
                    if (unit == CardioDistanceUnit.KILOMETERS) "km/h" else "mph"),
                color = c.text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun CardioSummaryValue(label: String, value: String, modifier: Modifier) {
    val c = useTheme()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = c.subtext, style = MaterialTheme.typography.labelMedium)
        Text(value, color = c.text, fontSize = 21.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardioActivityDetailScreen(uid: String, onBack: () -> Unit, onReplay: (RoutePrivacyChoice) -> Unit = {}) {
    val context = LocalContext.current
    val c = useTheme()
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val data by rememberCardioData(uid, refresh)
    val saved = data.saved
    val routePoints by rememberRecordingPoints(saved?.session, data.points)
    val settings = remember { SettingsRepository() }
    val unit by remember { settings.observeCardioDistanceUnit() }.collectAsStateWithLifecycle(CardioDistanceUnit.KILOMETERS)
    var title by rememberSaveable(uid) { mutableStateOf("") }
    var notes by rememberSaveable(uid) { mutableStateOf("") }
    var hydrated by rememberSaveable(uid) { mutableStateOf(false) }
    var savedTitle by rememberSaveable(uid) { mutableStateOf("") }
    var savedNotes by rememberSaveable(uid) { mutableStateOf("") }
    var editing by rememberSaveable(uid) { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var leavingScreen by remember { mutableStateOf(false) }
    var detailsSaved by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exportChoice by remember { mutableStateOf<RoutePrivacyChoice?>(null) }
    var exportFit by rememberSaveable(uid) { mutableStateOf(false) }
    var askReplay by remember { mutableStateOf(false) }
    var askExport by remember { mutableStateOf(false) }
    var askShare by remember { mutableStateOf(false) }
    var shareStudio by rememberSaveable(uid) { mutableStateOf(false) }
    var expandedMap by rememberSaveable(uid) { mutableStateOf(false) }
    var choseMapPresentation by rememberSaveable(uid) { mutableStateOf(false) }
    LaunchedEffect(saved?.session?.sessionUid, data.loading) {
        if (!choseMapPresentation && !data.loading && saved != null) {
            expandedMap = saved.session.sport.isOutdoor && data.points.any {
                it.quality == CardioPointQuality.ACCEPTED && MapCoordinate(it.sample.latitude, it.sample.longitude).valid
            }
            choseMapPresentation = true
        }
    }
    var previewRetry by remember { mutableIntStateOf(0) }
    val privatePreview by rememberPrivateRoutePreview(routePoints, previewRetry)
    val redactedSegments = (privatePreview as? CardioPrivateRoutePreview.Ready)?.segments
    LaunchedEffect(saved) { if (!hydrated && saved != null) {
        title = saved.title; notes = saved.notes
        savedTitle = saved.title; savedNotes = saved.notes; hydrated = true
    } }
    val hasUnsavedChanges = editing && hydrated && (title != savedTitle || notes != savedNotes)
    val hasDashboardMap = saved?.session?.sport?.isOutdoor == true && data.points.any {
        it.quality == CardioPointQuality.ACCEPTED && MapCoordinate(it.sample.latitude, it.sample.longitude).valid
    }
    fun requestBack() {
        if (!busy) {
            if (hasUnsavedChanges) { leavingScreen = true; confirmLeave = true }
            else if (hasDashboardMap && !expandedMap) expandedMap = true
            else onBack()
        }
    }
    BackHandler(enabled = expandedMap || hasDashboardMap || busy || hasUnsavedChanges) { requestBack() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { destination ->
        if (destination != null) scope.launch {
            busy = true
            try {
                val xml = withContext(Dispatchers.Default) { CardioGpxExporter.export(routePoints, savedTitle, exportChoice ?: RoutePrivacyChoice.ENDPOINT_HIDDEN) }
                withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openOutputStream(destination)).bufferedWriter(Charsets.UTF_8).use { it.write(xml) } }
            } catch (failure: Exception) { error = "GPX export failed: ${failure.message}" }
            finally { busy = false }
        }
    }
    val fitExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { destination ->
        if (destination != null) scope.launch {
            busy = true
            try {
                val activity = requireNotNull(saved)
                val choice = exportChoice ?: RoutePrivacyChoice.ENDPOINT_HIDDEN
                val bytes = withContext(Dispatchers.Default) {
                    com.ironlog.app.data.export.FitActivityCodec.export(activity, routePoints, choice)
                }
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(destination)).use { it.write(bytes) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = "FIT export failed: " + (failure.message ?: "Could not save file")
            } finally {
                busy = false
            }
        }
    }
    fun exportRoute(choice: RoutePrivacyChoice) {
        askExport = false
        exportChoice = choice
        if (exportFit) fitExport.launch("IronLog-activity.fit")
        else export.launch("IronLog-activity.gpx")
    }
    fun share(choice: RoutePrivacyChoice) { scope.launch {
        busy = true
        try {
            val activity = saved ?: return@launch
            val summary = "${savedTitle.ifBlank { activity.session.sport.displayName }} · ${if (!activity.session.sport.isOutdoor && activity.metrics.distanceMeters == 0.0) "Distance not entered" else cardioDistance(activity.metrics.distanceMeters, unit)} · Active ${cardioTime(activity.metrics.activeDurationMs)} · IronLog"
            val intent = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, summary)
            if (choice == RoutePrivacyChoice.SUMMARY_ONLY) intent.type = "text/plain"
            else {
                val xml = withContext(Dispatchers.Default) { CardioGpxExporter.export(routePoints, savedTitle, choice) }
                val file = withContext(Dispatchers.IO) { File(context.cacheDir, "exports/cardio-${java.util.UUID.randomUUID()}.gpx").apply { parentFile?.mkdirs(); writeText(xml) } }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                intent.type = "application/gpx+xml"
                intent.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                intent.clipData = android.content.ClipData.newRawUri("Activity route", uri)
            }
            context.startActivity(Intent.createChooser(intent, "Share activity"))
        } catch (failure: Exception) { error = "Sharing failed: ${failure.message}" }
        finally { busy = false }
    } }
    val savedMarkers by produceState<List<MapCoordinate>>(emptyList(), data.points, saved?.session, unit) {
        val activity = saved
        value = if (activity == null || data.points.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
            CardioSplitCalculator.boundaries(activity.session, data.points, unit).map { MapCoordinate(it.latitude, it.longitude) }
        }
    }
    val detailContent: @Composable () -> Unit = {
    Column(Modifier.fillMaxSize().background(c.card)
        .imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(saved?.session?.sport?.displayName ?: "Activity", color = c.text,
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { requestBack() }, enabled = !busy) { Text("Back") }
        }
        (error ?: data.error)?.let { Text(it, color = c.danger) }
        if (data.loading) CircularProgressIndicator()
        else if (saved == null) { Text("This saved activity is unavailable.", color = c.subtext); TextButton(onClick = { refresh++ }) { Text("Retry") } }
        else {
            if (data.points.isNotEmpty() && !hasDashboardMap) CardioRouteMap(remember(routePoints) { cardioRouteSegments(routePoints) }, splitMarkers = savedMarkers, dark = c.bg.luminance() < 0.5f,
                modifier = Modifier.fillMaxWidth().height(320.dp))
            if (saved.session.sport.isOutdoor && data.points.isNotEmpty() && !hasDashboardMap) {
                OutlinedButton(onClick = { expandedMap = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Expand activity map") }
                OutlinedButton(onClick = { askReplay = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Replay route · 2D / 3D") }
            } else if (!hasDashboardMap) Text(if (saved.session.sport.isOutdoor) "Replay unavailable · no GPS route recorded" else "Replay unavailable · indoor machine activities have no GPS route", color = c.subtext)
            Text(savedTitle.ifBlank { saved.session.sport.displayName }, color = c.text,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (savedNotes.isNotBlank()) Text(savedNotes, color = c.subtext)
            if (data.points.isEmpty()) Text(if (saved.session.sport.isOutdoor) "No GPS route recorded" else "Manual machine log · entered duration and machine distance. No GPS route recorded.", color = c.subtext)
            CardioMetricCard(saved.metrics, saved.session.sport, unit)
            val dateFormat = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
            saved.session.startedAt?.let { Text("Started ${dateFormat.format(java.util.Date(it.timestampEpochMs))}", color = c.subtext) }
            saved.session.endedAt?.let { Text("Finished ${dateFormat.format(java.util.Date(it.timestampEpochMs))}", color = c.subtext) }
            val rejected = data.points.count { it.quality != CardioPointQuality.ACCEPTED }
            val segments = remember(routePoints) { cardioRouteSegments(routePoints).size }
            if (saved.session.sport.isOutdoor) Text("GPS quality · $rejected excluded samples · $segments route ${if (segments == 1) "segment" else "segments"}. Gaps and paused movement are not connected.", color = c.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilterChip(unit == CardioDistanceUnit.KILOMETERS, { scope.launch { settings.setCardioDistanceUnit(CardioDistanceUnit.KILOMETERS) } }, label = { Text("km") })
                FilterChip(unit == CardioDistanceUnit.MILES, { scope.launch { settings.setCardioDistanceUnit(CardioDistanceUnit.MILES) } }, label = { Text("miles") })
            }
            OutlinedButton(onClick = {
                title = savedTitle; notes = savedNotes; error = null; editing = true
            }, enabled = !busy) { Text("Edit details") }
            if (detailsSaved) Text("Details saved", color = c.success)

            Text("Splits", color = c.text, fontSize = 20.sp)
            val splits = if (unit == CardioDistanceUnit.KILOMETERS) saved.splits else saved.mileSplits
            if (splits.isEmpty()) Text(if (saved.session.sport.isOutdoor) "Not enough recorded distance for splits." else "Splits unavailable for manual machine logs.", color = c.muted)
            splits.forEach { split ->
                Text("${split.index} · ${cardioDistance(split.distanceMeters, unit)}${if (!split.complete) " · partial" else ""}\nActive ${cardioTime(split.activeDurationMs)} · Elapsed ${cardioTime(split.elapsedDurationMs)}", color = c.subtext)
            }
            saved.metrics.movingDurationMs?.let { Text("Moving ${cardioTime(it)} · estimated from usable GPS", color = c.subtext) }
            if (saved.session.sport.usesPace) saved.metrics.movingPaceSecondsPerUnit(unit)?.let {
                Text("Moving pace ${paceLabel(it, unit)}", color = c.subtext)
            } else saved.metrics.movingSpeedPerHour(unit)?.let {
                Text(String.format(Locale.US, "Moving speed %.1f %s", it, if (unit == CardioDistanceUnit.KILOMETERS) "km/h" else "mph"), color = c.subtext)
            }
            saved.metrics.elevationGainMeters?.let { Text("Elevation gain +${cardioElevationText(it, unit)}", color = c.subtext) }
            if (data.points.isNotEmpty()) {
                OutlinedButton(onClick = { exportFit = false; askExport = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Export GPX")
                }
                if (saved.session.sport.isOutdoor) {
                    OutlinedButton(onClick = { exportFit = true; askExport = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Export FIT")
                    }
                }
            }
            Button(onClick = { shareStudio = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("create-share-card")) { Text("Create share card") }
            OutlinedButton(onClick = { if (data.points.isEmpty()) share(RoutePrivacyChoice.SUMMARY_ONLY) else askShare = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Share activity") }
            TextButton(onClick = { confirmDelete = true }, enabled = !busy) { Text("Delete activity") }
        }
    }
    }
    if (hasDashboardMap) CardioMapDashboard(
        title = saved.session.sport.displayName,
        headlineLabel = "${saved.session.sport.displayName.uppercase()} · SAVED",
        headlineValue = cardioTime(saved.metrics.activeDurationMs),
        statLines = listOfNotNull(saved.metrics.elevationGainMeters?.let { "Elevation gain +${cardioElevationText(it, unit)}" }),
        distance = cardioDistance(saved.metrics.distanceMeters, unit),
        summary = "Active ${cardioTime(saved.metrics.activeDurationMs)} · " +
            (if(saved.session.sport.usesPace) "Average pace ${paceLabel(saved.metrics.paceSecondsPerUnit(unit), unit)}"
            else String.format(Locale.US, "Average speed %.1f %s", saved.metrics.speedPerHour(unit), if(unit == CardioDistanceUnit.KILOMETERS) "km/h" else "mph")) +
            (saved.metrics.elevationGainMeters?.let { " \u00b7 +" + cardioElevationText(it, unit) } ?: ""),
        status = "Saved activity · GPS gaps remain disconnected",
        onBack = { requestBack() },
        onDetails = { expandedMap = false },
        map = { padding, retry -> CardioRouteMap(remember(routePoints) { cardioRouteSegments(routePoints) },
            splitMarkers = savedMarkers, dark = c.bg.luminance() < 0.5f, modifier = Modifier.fillMaxSize(),
            dashboard = true, cameraPadding = padding, reloadRequest = retry) },
        actions = { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { askReplay = true }, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Replay · 3D") }
            OutlinedButton(onClick = { shareStudio = true }, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Share card") }
        } },
        options = { TextButton(onClick = { expandedMap = false }) { Text("Details, splits, edit & export") } },
    )
    if (!expandedMap) {
        if (hasDashboardMap) {
            ModalBottomSheet(onDismissRequest = { requestBack() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
                containerColor = c.card, modifier = Modifier.fillMaxHeight(.68f)) {
                detailContent()
            }
        } else detailContent()
    }
    if (shareStudio && saved != null) CardioShareStudio(
        ShareCardSource(savedTitle.ifBlank { saved.session.sport.displayName }, saved.session.sport, saved.metrics, unit,
            routePoints, saved.session.startedAt?.timestampEpochMs),
        onDismiss = { shareStudio = false })
    if (editing) AlertDialog(
        onDismissRequest = { if (!busy) { if (hasUnsavedChanges) { leavingScreen = true; confirmLeave = true } else editing = false } },
        title = { Text("Edit activity") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            error?.let { Text(it, color = c.danger) }
            OutlinedTextField(title, { if (it.length <= 120) title = it }, enabled = !busy, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { if (it.length <= 4000) notes = it }, enabled = !busy, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                if (!busy) {
                    val submittedTitle = title
                    val submittedNotes = notes
                    busy = true
                    scope.launch {
                        try {
                            CardioRepository().updateMetadata(uid, submittedTitle, submittedNotes)
                            savedTitle = submittedTitle.trim(); savedNotes = submittedNotes.trim()
                            if (title == submittedTitle) title = savedTitle
                            if (notes == submittedNotes) notes = savedNotes
                            detailsSaved = true; error = null; editing = false; refresh++
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { error = failure.message }
                        finally { busy = false }
                    }
                }
            }, enabled = !busy && hasUnsavedChanges) { Text(if (busy) "Saving…" else "Save details") }
        } },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            if (hasUnsavedChanges) { leavingScreen = false; confirmLeave = true } else editing = false
        }) { Text("Close editor") } },
    )
    if (confirmLeave) AlertDialog(onDismissRequest = { confirmLeave = false },
        title = { Text("Discard unsaved details?") },
        text = { Text("Your saved activity and route stay unchanged. Title and note edits have not been saved.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; editing = false; title = savedTitle; notes = savedNotes; if (leavingScreen) { if (hasDashboardMap && !expandedMap) expandedMap = true else onBack() } }) { Text("Discard edits") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") } })
    if (askReplay) AlertDialog(onDismissRequest = { askReplay = false }, title = { Text("Replay location privacy") },
        text = { Column {
            Text("Hidden endpoints remove every passage within 200 metres of your start and finish before replay loads. Map and terrain tiles are requested from OpenFreeMap and Mapterhorn only for visible map areas.")
            TextButton(onClick = { askReplay = false; onReplay(RoutePrivacyChoice.ENDPOINT_HIDDEN) }) { Text("Replay with hidden endpoints") }
            TextButton(onClick = { askReplay = false; onReplay(RoutePrivacyChoice.FULL_ROUTE) }) { Text("Replay full route · includes start and finish") }
        } }, confirmButton = { TextButton(onClick = { askReplay = false }) { Text("Cancel") } })
    if (askExport || askShare) AlertDialog(onDismissRequest = { askExport = false; askShare = false }, title = { Text("Choose location privacy") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("A full route can reveal your home or workplace. Hidden endpoints remove every passage within 200 metres of the start and finish.")
            if (askShare) TextButton(onClick = { askShare = false; share(RoutePrivacyChoice.SUMMARY_ONLY) }) { Text("Summary only · no route") }
            when {
                privatePreview is CardioPrivateRoutePreview.Failed -> {
                    Text((privatePreview as CardioPrivateRoutePreview.Failed).message, color = c.danger)
                    TextButton(onClick = { previewRetry++ }) { Text("Retry private preview") }
                }
                redactedSegments == null -> Text("Preparing private route preview…")
                redactedSegments!!.isEmpty() -> Text("No shareable route remains after hiding the endpoints. Share a summary without a route instead.")
                else -> {
                    Text("Hidden-endpoint preview · only this route is included")
                    CardioRouteMap(redactedSegments!!, dark = c.bg.luminance() < 0.5f,
                        modifier = Modifier.fillMaxWidth().height(260.dp), showRouteEndpoints = false)
                }
            }
            TextButton(enabled = !redactedSegments.isNullOrEmpty(), onClick = {
                if (askShare) { askShare = false; share(RoutePrivacyChoice.ENDPOINT_HIDDEN) }
                else exportRoute(RoutePrivacyChoice.ENDPOINT_HIDDEN)
            }) { Text("Route with hidden endpoints") }
            TextButton(onClick = {
                if (askShare) { askShare = false; share(RoutePrivacyChoice.FULL_ROUTE) }
                else exportRoute(RoutePrivacyChoice.FULL_ROUTE)
            }) { Text("Full route · includes start and finish") }
        } }, confirmButton = { TextButton(onClick = { askExport = false; askShare = false }) { Text("Cancel") } })
    if (confirmDelete) AlertDialog(onDismissRequest = { if (!busy) confirmDelete = false }, title = { Text("Delete this activity?") },
        text = { Text("The saved activity and its route will be permanently deleted.") },
        confirmButton = { TextButton(enabled = !busy, onClick = { busy = true; scope.launch { try {
            CardioRepository().delete(uid)
            com.ironlog.app.widget.WidgetUpdateWorker.enqueueOneTime(context)
            onBack()
        } catch (failure: Exception) { error = failure.message } finally { busy = false; confirmDelete = false } } }) { Text("Delete") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { confirmDelete = false }) { Text("Cancel") } })
}
