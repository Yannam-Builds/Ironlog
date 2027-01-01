package com.ironlog.app.services.location

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.provider.Settings
import com.google.android.gms.location.*
import com.ironlog.app.domain.cardio.CardioRouteSample
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow

internal fun liveCardioLocationRequest(config: CardioLocationConfig): LocationRequest =
    LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, config.intervalMs)
        .setMinUpdateIntervalMillis(config.minimumIntervalMs)
        .setMaxUpdateDelayMillis(config.maxBatchDelayMs)
        .setMaxUpdateAgeMillis(0)
        .setWaitForAccurateLocation(false).build()

class FusedLocationSource(context: Context) : CardioLocationSource {
    private val context = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(this.context)
    @SuppressLint("MissingPermission")
    override fun events(config: CardioLocationConfig): Flow<CardioLocationEvent> = callbackFlow {
        fun publish(event: CardioLocationEvent) {
            if (trySend(event).isFailure) close(IllegalStateException("GPS queue filled. Recording was interrupted; reopen and resume."))
        }
        val callback = object : LocationCallback() {
            override fun onLocationAvailability(value: LocationAvailability) {
                publish(CardioLocationEvent.Availability(value.isLocationAvailable))
            }
            override fun onLocationResult(result: LocationResult) {
                val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
                val samples = result.locations.map { l ->
                    CardioRouteSample(l.latitude, l.longitude, if(l.hasAccuracy()) l.accuracy.toDouble() else Double.POSITIVE_INFINITY,
                        l.time, l.elapsedRealtimeNanos / 1000000, boot,
                        l.altitude.takeIf { l.hasAltitude() }, l.verticalAccuracyMeters.toDouble().takeIf { l.hasVerticalAccuracy() },
                        l.speed.toDouble().takeIf { l.hasSpeed() }, l.bearing.toDouble().takeIf { l.hasBearing() })
                }
                if (samples.size > 256) close(IllegalStateException("GPS batch exceeded its safe limit. Reopen and resume."))
                else publish(CardioLocationEvent.Samples(samples))
            }
        }
        // No cached fix enters the recording stream. The map has its own display-only last-known preview.
        val request = liveCardioLocationRequest(config)
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper()).addOnFailureListener { close(it) }
        } catch (failure: Exception) { close(failure) }
        awaitClose { client.removeLocationUpdates(callback) }
    }.buffer(32)
}
