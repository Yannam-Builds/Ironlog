package com.ironlog.app.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ironlog.app.data.objectbox.AppSettingEntity_
import com.ironlog.app.data.objectbox.ObjectBox
import com.ironlog.app.data.objectbox.BodyMeasurementEntity
import com.ironlog.app.data.objectbox.BodyMeasurementEntity_
import com.ironlog.app.data.repository.CardioRepository
import com.ironlog.app.data.repository.CARDIO_DISTANCE_UNIT_KEY
import com.ironlog.app.data.repository.resolveCardioDistanceUnit
import com.ironlog.app.domain.cardio.TrainingTimelinePolicy
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that refreshes all IronLog widgets every 30 minutes.
 *
 * Also call [enqueueOneTime] after any workout is saved to push a debounced near-immediate update.
 */
class WidgetUpdateWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(com.ironlog.app.data.objectbox.DatabaseIo) {
        runCatching {
            val manager = GlanceAppWidgetManager(applicationContext)
            val widgets = listOf(BadgeWidget(), DashboardWidget(), WarRoomWidget(), BodyWeightWidget(), TrainingSummaryWidget())
                .map { widget -> widget to manager.getGlanceIds(widget.javaClass) }
                .filter { (_, ids) -> ids.isNotEmpty() }
            if (widgets.isEmpty()) return@runCatching

            val box = ObjectBox.store
            val history = com.ironlog.app.data.repository.HistoryRepository(box).completedSnapshotBlocking()
            val settingBox = box.boxFor(com.ironlog.app.data.objectbox.AppSettingEntity::class.java)
            fun setting(key: String): String? = settingBox.query(AppSettingEntity_.key.equal(key))
                .build().use { it.findFirst()?.value }
            val rawSettings = setting("ironlog_settings")
            val settings = runCatching { org.json.JSONObject(rawSettings.orEmpty()) }.getOrNull()
            val weeklyGoal = settings?.optInt("weeklyGoalDays", 4)?.coerceIn(1, 7) ?: 4
            val base = WidgetDataRepository(box).buildWidgetState(history, weeklyGoal)
            val now = Instant.ofEpochMilli(base.lastUpdatedEpochMs)

            val weights = if (widgets.any { it.first is BodyWeightWidget }) box.callInReadTx {
                val weightBox = box.boxFor(BodyMeasurementEntity::class.java)
                val valid = BodyMeasurementEntity_.bodyweight.greater(0.0)
                    .and(BodyMeasurementEntity_.bodyweight.lessOrEqual(1000.0))
                    .and(BodyMeasurementEntity_.measuredAt.lessOrEqual(now.toEpochMilli()))
                val latest = weightBox.query(valid).orderDesc(BodyMeasurementEntity_.measuredAt).build().use { it.findFirst() }
                val cutoff = now.minusSeconds(30L * 24 * 60 * 60).toEpochMilli()
                val recent = weightBox.query(valid.and(BodyMeasurementEntity_.measuredAt.greaterOrEqual(cutoff)))
                    .orderDesc(BodyMeasurementEntity_.measuredAt).build().use { it.find(0, 60) }
                latest?.toWidgetWeightPoint() to recent.asReversed().mapNotNull { it.toWidgetWeightPoint() }
            } else null
            val summary = if (widgets.any { it.first is TrainingSummaryWidget }) {
                val zone = ZoneId.systemDefault()
                val start = now.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay(zone).toInstant()
                val cardio = CardioRepository(box).completed(sinceEpochMs = start.toEpochMilli())
                val totals = TrainingTimelinePolicy.weekly(history, cardio, now, zone)
                WidgetActivitySummary(
                    totals.strengthCount, totals.strengthVolumeKg, totals.run.distanceMeters, totals.bike.distanceMeters,
                    totals.run.count + totals.bike.count + totals.otherCardio.count, totals.combinedActiveMinutes,
                )
            } else null
            val state = base.copy(
                latestWeight = weights?.first,
                recentWeights = weights?.second.orEmpty(),
                weightUnit = settings?.optString("weightUnit", "kg") ?: "kg",
                distanceUnit = resolveCardioDistanceUnit(setting(CARDIO_DISTANCE_UNIT_KEY), rawSettings).name,
                activitySummary = summary,
            )
            for ((widget, ids) in widgets) {
                val snapshot = when (widget) {
                    is BodyWeightWidget -> state.copy(activitySummary = null)
                    is TrainingSummaryWidget -> state.copy(latestWeight = null, recentWeights = emptyList())
                    else -> base
                }
                ids.forEach { id -> updateAppWidgetState(applicationContext, WidgetStateDefinition, id) { snapshot } }
                widget.updateAll(applicationContext)
            }
        }.fold(
            onSuccess = { Result.success() },
            onFailure = { Result.retry() },
        )
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "ironlog_widget_refresh"
        private const val ONETIME_WORK_NAME  = "ironlog_widget_refresh_now"

        /**
         * Enqueue the periodic 30-minute refresh. Call once from Application.onCreate().
         */
        fun enqueuePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<WidgetUpdateWorker>(30, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /**
         * Enqueue a debounced one-time refresh (e.g. after workout saved).
         * Uses REPLACE policy with a 2-second initial delay to natively debounce rapid-fire triggers
         * (e.g. rapid database writes during active tracking).
         */
        fun enqueueOneTime(context: Context) {
            val request = OneTimeWorkRequestBuilder<WidgetUpdateWorker>()
                .setInitialDelay(2, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONETIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}


private fun BodyMeasurementEntity.toWidgetWeightPoint(): WidgetWeightPoint? =
    bodyweight?.takeIf { it.isFinite() && it > 0.0 }?.let { WidgetWeightPoint(measuredAt, it) }
