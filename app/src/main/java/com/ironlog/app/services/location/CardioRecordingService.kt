package com.ironlog.app.services.location

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.ironlog.app.services.CardioVoiceCoach
import com.ironlog.app.services.CardioVoiceAvailability
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.data.repository.CardioRecordingRoute
import com.ironlog.app.domain.cardio.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.UUID

/** State describes durable transitions; a fix in PREPARING is never a recorded track point. */
data class CardioServiceState(
    val ownerUid: String? = null,
    val status: CardioStatus? = null,
    val latestLocation: CardioRouteSample? = null,
    val availability: Boolean = false,
    val error: String? = null,
    val busy: Boolean = false,
    val savedUid: String? = null,
    val fixReady: Boolean = false,
    val failedOwnerUid: String? = null,
    val voiceAvailability: CardioVoiceAvailability = CardioVoiceAvailability.OFF,
    val pendingOwnerUid: String? = null,
)

internal fun cardioServiceErrorForSession(state: CardioServiceState, uid: String): String? =
    state.error.takeIf { state.ownerUid == uid || state.failedOwnerUid == uid }

class CardioRecordingService : Service() {
    companion object {
        private const val CHANNEL = "cardio_recording"
        private const val WAKE_TIMEOUT_MS = 10 * 60_000L
        private const val WAKE_RENEW_MS = WAKE_TIMEOUT_MS / 2
        private const val NOTIFICATION = 4107
        private const val PREPARE = "cardio_prepare"
        private const val CANCEL_PREPARATION = "cardio_cancel_preparation"
        private const val SPORT = "cardio_sport"
        private val mutableState = MutableStateFlow(CardioServiceState())
        val state: StateFlow<CardioServiceState> = mutableState.asStateFlow()
        private val mutableRoute = MutableStateFlow<CardioRecordingRoute?>(null)
        internal val route = mutableRoute.asStateFlow()
        @Volatile private var live: CardioRecordingService? = null
        /** Test sources can be installed in an isolated test process before starting the service. */
        @Volatile internal var sourceFactory: (Context) -> CardioLocationSource = { FusedLocationSource(it) }
        @Volatile internal var beforePrepare: (suspend () -> Unit)? = null

        fun prerequisites(context: Context): CardioStartPrerequisites = CardioStartPrerequisites(
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED,
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED,
            LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java)),
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS,
        )
        fun prepare(context: Context, sport: CardioSport, uid: String): CardioStartBlocker {
            if (!sport.isOutdoor) return CardioStartBlocker.LOCATION_PROVIDER_UNAVAILABLE
            val blocker = CardioPermissionPolicy.blocker(prerequisites(context))
            if (blocker != CardioStartBlocker.NONE) return blocker
            if (uid.isBlank()) return CardioStartBlocker.LOCATION_PROVIDER_UNAVAILABLE
            val existing = live
            val pending = state.value.pendingOwnerUid
            if (pending == uid) return CardioStartBlocker.NONE
            if (pending != null || (existing?.session != null && existing.session?.sessionUid != uid)) {
                return CardioStartBlocker.LOCATION_PROVIDER_UNAVAILABLE
            }
            mutableState.update { it.copy(pendingOwnerUid = uid) }
            return try {
                ContextCompat.startForegroundService(context, Intent(context, CardioRecordingService::class.java)
                    .setAction(PREPARE).putExtra(CardioNotificationActions.SESSION_UID, uid).putExtra(SPORT, sport.name))
                CardioStartBlocker.NONE
            } catch (failure: Exception) {
                timber.log.Timber.e(failure, "Could not start location service")
                mutableState.update { it.copy(pendingOwnerUid = null, failedOwnerUid = uid, error = "Could not start GPS recording. Reopen the recording screen and retry.") }
                CardioStartBlocker.LOCATION_PROVIDER_UNAVAILABLE
            }
        }
        internal fun cancelPreparation(context: Context, uid: String): Boolean = try {
            context.startService(Intent(context, CardioRecordingService::class.java)
                .setAction(CANCEL_PREPARATION).putExtra(CardioNotificationActions.SESSION_UID, uid)) != null
        } catch (failure: Exception) {
            timber.log.Timber.w(failure, "Could not cancel GPS preparation")
            false
        }

        @Suppress("UNUSED_PARAMETER")
        fun sendAction(context: Context, uid: String, type: CardioCommandType): Boolean {
            if (type !in setOf(CardioCommandType.START, CardioCommandType.PAUSE, CardioCommandType.RESUME, CardioCommandType.FINISH, CardioCommandType.DISCARD)) return false
            val service = live ?: return false
            if (!CardioRecordingPolicy.owns(state.value.ownerUid, uid)) return false
            return service.enqueue(Message.Action(uid, type))
        }
    }

    private sealed interface Message {
        data class Prepare(val uid: String, val sport: CardioSport) : Message
        data class Action(val uid: String, val type: CardioCommandType) : Message
        data class CancelPreparation(val uid: String) : Message
        data class Location(val generation: Long, val event: CardioLocationEvent) : Message
        data class VoicePreference(val enabled: Boolean, val unit: CardioDistanceUnit) : Message
        data object Heartbeat : Message
        data class Failure(val explanation: String) : Message
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val inbox = Channel<Message>(32)
    private val repository by lazy { CardioRepository() }
    private var session: CardioSession? = null
    private var sourceJob: Job? = null
    private var generation = 0L
    private var pendingResume = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var renewWakeAtMs = 0L
    private var stopping = false
    private var interruptedLocally = false
    private var attemptedUid: String? = null
    private var cancellingPreparation = false
    private val autoPause = CardioAutoPauseDetector()
    private var voice: CardioVoiceCoach? = null
    private val voiceEnabled = MutableStateFlow(false)
    private var voiceUnit = CardioDistanceUnit.KILOMETERS
    private var routeJob: Job? = null

    private fun clock() = CardioClock(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
        Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0))
    private fun command(type: CardioCommandType) = CardioCommand(session!!.sessionUid, UUID.randomUUID().toString(), type, clock())
    private fun enqueue(message: Message): Boolean {
        if (stopping) return false
        if (inbox.trySend(message).isSuccess) return true
        // A full queue is a visible interruption, never an unreported lost command or point.
        scope.launch { inbox.send(Message.Failure("Recording queue filled. Recording was interrupted; reopen and resume.")) }
        return false
    }
    override fun onCreate() {
        super.onCreate()
        live = this
        voice = runCatching { CardioVoiceCoach(this) { availability -> mutableState.update { it.copy(voiceAvailability = availability) } } }
            .getOrElse { mutableState.update { it.copy(voiceAvailability = CardioVoiceAvailability.UNAVAILABLE) }; null }
        scope.launch {
            val settings = SettingsRepository()
            combine(settings.observeCardioVoiceEnabled(), settings.observeCardioDistanceUnit()) { enabled, unit -> Message.VoicePreference(enabled, unit) }
                .collect { inbox.send(it) }
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Outdoor recording", NotificationManager.IMPORTANCE_LOW))
        scope.launch {
            for (message in inbox) {
                if (stopping) break
                try {
                    when (message) {
                        is Message.Prepare -> prepareSession(message)
                        is Message.Action -> action(message)
                        is Message.CancelPreparation -> cancelPreparation(message)
                        is Message.Location -> if (message.generation == generation) location(message.event)
                        is Message.VoicePreference -> {
                            voiceUnit = message.unit
                            voice?.setEnabled(message.enabled)
                            if (message.enabled) mutableRoute.value?.analysis?.let { voice?.progress(it, voiceUnit) }
                            voiceEnabled.value = message.enabled
                        }
                        Message.Heartbeat -> heartbeat()
                        is Message.Failure -> interrupt(message.explanation)
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    timber.log.Timber.e(failure, "Recording command failed")
                    interrupt("Recording could not continue: ${failure.message ?: "check location access and retry"}")
                }
            }
        }
        scope.launch { while (isActive) { delay(5000); inbox.send(Message.Heartbeat) } }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uid = intent?.getStringExtra(CardioNotificationActions.SESSION_UID)
        if (intent?.action == CANCEL_PREPARATION && !uid.isNullOrBlank()) {
            if (attemptedUid == uid && !stopping) {
                cancellingPreparation = true
                scope.launch { inbox.send(Message.CancelPreparation(uid)) }
            } else if (attemptedUid == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action != PREPARE) { if (attemptedUid == null) stopSelf(startId); return START_NOT_STICKY }
        val sport = runCatching { CardioSport.valueOf(intent.getStringExtra(SPORT).orEmpty()) }.getOrNull()
        if (uid.isNullOrBlank() || sport == null || !sport.isOutdoor) { if(session == null) stopSelf(startId); return START_NOT_STICKY }
        if (attemptedUid != null && attemptedUid != uid) {
            mutableState.update { it.copy(pendingOwnerUid = null, failedOwnerUid = uid, error = "Return to the current cardio session first.") }
            return START_NOT_STICKY
        }
        attemptedUid = uid
        if (session == null) mutableState.update { it.copy(failedOwnerUid = null, error = null) }
        // Must precede repository I/O and source startup (Android's foreground deadline).
        try {
            val serviceType = if (android.os.Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(this, NOTIFICATION, notification(uid), serviceType)
        }
        catch (failure: Exception) {
            timber.log.Timber.e(failure, "Could not enter location foreground mode")
            mutableState.update { it.copy(pendingOwnerUid = null, failedOwnerUid = uid, error = "GPS access was lost. Grant precise location and retry.") }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        enqueue(Message.Prepare(uid, sport))
        return START_NOT_STICKY
    }
    private suspend fun prepareSession(message: Message.Prepare) {
        if (session != null) {
            mutableState.update { it.copy(pendingOwnerUid = null) }
            if (!cancellingPreparation && session?.sessionUid == message.uid && sourceJob == null && session?.status == CardioStatus.PREPARING) startSource()
            return
        }
        beforePrepare?.invoke()
        repository.recoverInterrupted(clock(), message.uid)
        val prepared = repository.prepare(message.sport, clock(), message.uid)
        check(prepared.status !in setOf(CardioStatus.COMPLETED, CardioStatus.DISCARDED)) { "This activity has already ended" }
        session = prepared
        mutableState.value = CardioServiceState(ownerUid = prepared.sessionUid, status = prepared.status, voiceAvailability = state.value.voiceAvailability)
        if (!cancellingPreparation && prepared.status in setOf(CardioStatus.PREPARING, CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) startSource()
        routeJob = scope.launch {
            // The screen and offline voice share analysis only while either needs it.
            combine(mutableRoute.subscriptionCount, voiceEnabled) { screens, speaking -> screens > 0 || speaking }
                .distinctUntilChanged().collectLatest { observing ->
                    if (!observing) {
                        mutableRoute.value = null
                        return@collectLatest
                    }
                    repository.observeRecordingRoute(prepared.sessionUid).retryWhen { failure, _ ->
                        timber.log.Timber.w(failure, "Could not read the recorded route")
                        mutableRoute.update { (it ?: CardioRecordingRoute(prepared)).copy(error = "Could not load the route. Retrying…") }
                        delay(5000)
                        true
                    }.collect { route ->
                        val previous = mutableRoute.value
                        mutableRoute.value = route
                        if (voiceEnabled.value && route.analysis != previous?.analysis && route.session?.status != CardioStatus.COMPLETED)
                            voice?.progress(route.analysis, voiceUnit)
                    }
                }
        }
        publish()
    }

    private suspend fun cancelPreparation(message: Message.CancelPreparation) {
        if (session?.sessionUid != message.uid || session?.status != CardioStatus.PREPARING) return
        session = repository.cancelPreparation(command(CardioCommandType.DISCARD)) ?: return
        publish()
        shutdown()
    }

    private fun startSource() {
        if (sourceJob != null) return
        generation++
        val currentGeneration = generation
        renewRecordingWakeLock()
        sourceJob = scope.launch {
            try {
                sourceFactory(this@CardioRecordingService).events(CardioLocationConfig()).collect { inbox.send(Message.Location(currentGeneration, it)) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { inbox.send(Message.Location(currentGeneration, CardioLocationEvent.Failure("GPS stopped. Check precise location access and location services, then resume."))) }
        }
    }
    // A stalled recorder cannot keep the CPU awake indefinitely.
    private fun renewRecordingWakeLock() {
        val now = SystemClock.elapsedRealtime()
        val lock = wakeLock ?: getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IronLog:CardioRecording")
            .also { it.setReferenceCounted(false); wakeLock = it }
        if (!lock.isHeld || now >= renewWakeAtMs) {
            lock.acquire(WAKE_TIMEOUT_MS)
            renewWakeAtMs = now + WAKE_RENEW_MS
        }
    }

    private fun stopSource() {
        autoPause.reset()
        generation++
        sourceJob?.cancel(); sourceJob = null
        wakeLock?.let { if(it.isHeld) it.release() }; wakeLock = null
    }
    private suspend fun action(message: Message.Action) {
        if (session?.sessionUid != message.uid) return
        when (message.type) {
            CardioCommandType.START -> {
                if (session?.status != CardioStatus.PREPARING) return
                if (!CardioRecordingPolicy.fixReady(state.value.latestLocation, clock())) {
                    mutableState.update { it.copy(error = "Wait for an accurate GPS fix before starting.", fixReady = false) }; return
                }
                val p = prerequisites(this)
                if (!p.fineLocation || !p.locationEnabled || !p.playServicesAvailable) { interrupt("Enable precise location and location services, then retry."); return }
                startSource()
                session = repository.command(command(CardioCommandType.START))
                interruptedLocally = false
                mutableState.update { it.copy(error = null) }
            }
            CardioCommandType.RESUME -> {
                if (interruptedLocally) {
                    session?.let { current ->
                        CardioRecordingPolicy.interruptionForStoppedSource(current, UUID.randomUUID().toString())?.let { recovery ->
                            session = repository.command(recovery)
                        }
                    }
                }
                if (session?.status !in setOf(CardioStatus.PAUSED, CardioStatus.INTERRUPTED, CardioStatus.AUTOPAUSED)) return
                val p = prerequisites(this)
                if (!p.fineLocation || !p.locationEnabled || !p.playServicesAvailable) {
                    mutableState.update { it.copy(error = "Enable precise location and location services, then resume.") }; return
                }
                pendingResume = true
                mutableState.update { it.copy(busy = true, fixReady = false, error = "Acquiring GPS before resuming…") }
                startSource()
            }
            CardioCommandType.PAUSE -> {
                pendingResume = false
                if (session?.status in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) session = repository.command(command(CardioCommandType.PAUSE))
                stopSource()
                mutableState.update { it.copy(busy = false, availability = false, fixReady = false) }
            }
            CardioCommandType.FINISH -> {
                if (session?.status !in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED, CardioStatus.PAUSED, CardioStatus.INTERRUPTED, CardioStatus.FINALIZING)) return
                pendingResume = false
                stopSource()
                mutableState.update { it.copy(busy = true, status = CardioStatus.FINALIZING) }
                try {
                    val saved = repository.finalize(command(CardioCommandType.FINISH))
                    session = saved.session
                    mutableState.update { it.copy(status = CardioStatus.COMPLETED, savedUid = saved.session.sessionUid, busy = false, error = null) }
                    shutdown()
                } catch (failure: Exception) {
                    interruptedLocally = true
                    session = repository.getSession(message.uid)
                    session?.let { current ->
                        CardioRecordingPolicy.interruptionForStoppedSource(current, UUID.randomUUID().toString())?.let { recovery ->
                            session = repository.command(recovery)
                        }
                    }
                    mutableState.update { it.copy(status = session?.status, busy = false, error = "Could not save activity. Tap Finish to retry.") }
                }
            }
            CardioCommandType.DISCARD -> {
                pendingResume = false
                session = repository.command(command(CardioCommandType.DISCARD))
                stopSource()
                publish(); shutdown()
            }
            else -> return
        }
        publish()
    }
    private suspend fun location(event: CardioLocationEvent) {
        when (event) {
            is CardioLocationEvent.Availability -> mutableState.update { it.copy(availability = event.available) }
            is CardioLocationEvent.Failure -> interrupt(event.explanation)
            is CardioLocationEvent.Samples -> {
                val now = clock()
                val latest = event.samples.maxByOrNull { it.elapsedRealtimeMs }
                if (latest != null) mutableState.update { it.copy(latestLocation = latest, availability = true,
                    fixReady = CardioRecordingPolicy.fixReady(latest, now)) }
                if (pendingResume && CardioRecordingPolicy.fixReady(latest, now)) {
                    // Resume is committed at receipt time; acquisition time remains paused.
                    session = repository.command(command(CardioCommandType.RESUME))
                    pendingResume = false
                    interruptedLocally = false
                    mutableState.update { it.copy(busy = false, error = null) }
                }
                session?.let { if(it.status in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) session = repository.appendSamples(it.sessionUid, event.samples, now) }
                for (sample in event.samples.sortedBy { it.elapsedRealtimeMs }) {
                    val current = session ?: break
                    val automatic = autoPause.observe(current.sport, current.status, sample, now) ?: continue
                    val committed = repository.command(command(automatic))
                    session = committed
                    if (committed?.events?.lastOrNull()?.type == automatic) voice?.transition(automatic)
                }
            }
        }
        publish()
    }
    private suspend fun heartbeat() {
        val current = session ?: return
        val p = prerequisites(this)
        if (sourceJob != null && (!p.fineLocation || !p.locationEnabled || !p.playServicesAvailable)) {
            interrupt("GPS access is unavailable. Enable precise location and location services, then resume."); return
        }
        if (sourceJob?.isActive == true) renewRecordingWakeLock()
        if(!interruptedLocally && current.status in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) session = repository.appendSamples(current.sessionUid, emptyList(), clock())
        mutableState.update { it.copy(fixReady = CardioRecordingPolicy.fixReady(it.latestLocation, clock())) }
        publish()
    }
    private suspend fun interrupt(explanation: String) {
        interruptedLocally = true
        pendingResume = false
        stopSource()
        try {
            session?.let { if(it.status in setOf(CardioStatus.RECORDING, CardioStatus.PAUSED, CardioStatus.AUTOPAUSED)) session = repository.command(command(CardioCommandType.INTERRUPT)) }
        } catch (_: Exception) {
            // Keep the last durable checkpoint intact; reopen recovery closes there.
        }
        mutableState.update { it.copy(status = if(session?.status in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) CardioStatus.INTERRUPTED else session?.status,
            pendingOwnerUid = null, failedOwnerUid = if (session == null) attemptedUid else null,
            availability = false, fixReady = false, busy = false, error = explanation) }
        publish(preserveStatus = true)
        if(session == null) shutdown()
    }
    private fun publish(preserveStatus: Boolean = false) {
        session?.let { current ->
            mutableState.update { it.copy(ownerUid = current.sessionUid, status = if(preserveStatus) it.status else current.status) }
            if (!stopping) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(current.sessionUid))
        }
    }
    private fun notification(uid: String): Notification {
        val status = state.value.status
        val builder = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("IronLog outdoor recording").setContentText(state.value.error ?: if (status == CardioStatus.AUTOPAUSED) "Automatically paused - GPS watching for movement" else status?.name?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "Preparing GPS")
            .setContentIntent(CardioNotificationActions.open(this,uid)).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if(status in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) builder.addAction(0,if (status == CardioStatus.AUTOPAUSED) "Pause manually" else "Pause",CardioNotificationActions.command(this,uid,CardioCommandType.PAUSE))
        if(status in setOf(CardioStatus.PAUSED,CardioStatus.INTERRUPTED,CardioStatus.AUTOPAUSED)) builder.addAction(0,"Resume",CardioNotificationActions.command(this,uid,CardioCommandType.RESUME))
        builder.addAction(0,"Open",CardioNotificationActions.open(this,uid))
        builder.addAction(0,"Discard…",CardioNotificationActions.open(this,uid,true))
        return builder.build()
    }
    private fun shutdown() {
        stopping = true
        routeJob?.cancel(); routeJob = null
        voice?.close(); voice = null
        stopSource()
        if(live === this) live = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        routeJob?.cancel(); routeJob = null
        voice?.close(); voice = null
        stopSource()
        if(live === this) live = null
        scope.cancel(); inbox.close()
        mutableRoute.value = null
        if (state.value.status !in setOf(CardioStatus.COMPLETED, CardioStatus.DISCARDED)) {
            mutableState.update { it.copy(ownerUid = null, pendingOwnerUid = null, status = if (it.status in setOf(CardioStatus.RECORDING, CardioStatus.PAUSED, CardioStatus.AUTOPAUSED)) CardioStatus.INTERRUPTED else it.status,
                availability = false, fixReady = false, busy = false, error = it.error ?: "Recording service stopped. Reopen the recording screen and resume.") }
        }
        // No async write after ownership ends: the next visible prepare recovers at the durable checkpoint.
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
