package com.ironlog.app.domain.cardio

import com.ironlog.app.data.repository.CardioSavedActivity
import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.ui.model.HistoryEntry
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class TrainingActivityFilter { ALL, STRENGTH, RUN, BIKE, WALK, TREADMILL, STATIONARY_BIKE, ROWER, STAIRMASTER }

sealed class TrainingActivity {
    abstract val key: String
    abstract val occurredAt: Instant
    data class Strength(val workout: HistoryEntry, override val occurredAt: Instant) : TrainingActivity() {
        override val key = "strength:${workout.id}"
    }
    data class Cardio(val activity: CardioSavedActivity, override val occurredAt: Instant) : TrainingActivity() {
        override val key = "cardio:${activity.session.sessionUid}"
    }
}

data class CardioWeekTotal(val count: Int = 0, val distanceMeters: Double = 0.0, val activeDurationMs: Long = 0)
data class TrainingWeekTotals(val strengthCount: Int, val strengthVolumeKg: Double, val strengthDurationMs: Long,
    val run: CardioWeekTotal, val bike: CardioWeekTotal, val otherCardio: CardioWeekTotal = CardioWeekTotal()) {
    val combinedActiveMinutes: Long get() = (strengthDurationMs + run.activeDurationMs + bike.activeDurationMs + otherCardio.activeDurationMs) / 60000
}

object TrainingTimelinePolicy {
    fun activities(strength: List<HistoryEntry>, cardio: List<CardioSavedActivity>, filter: TrainingActivityFilter = TrainingActivityFilter.ALL,
        now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): List<TrainingActivity> = buildList {
        if (filter in setOf(TrainingActivityFilter.ALL, TrainingActivityFilter.STRENGTH)) strength.forEach { workout ->
            parseHistoryInstant(workout.date, zone)?.takeIf { !it.isAfter(now) }?.let { add(TrainingActivity.Strength(workout, it)) }
        }
        if (filter != TrainingActivityFilter.STRENGTH) cardio.forEach { activity ->
            val start = activity.session.startedAt?.timestampEpochMs?.let(Instant::ofEpochMilli)
            if (activity.session.status == CardioStatus.COMPLETED && start != null && !start.isAfter(now) &&
                (filter == TrainingActivityFilter.ALL || filter.name == activity.session.sport.name)) add(TrainingActivity.Cardio(activity, start))
        }
    }.sortedWith(compareByDescending<TrainingActivity> { it.occurredAt }.thenBy { it.key })

    fun weekly(strength: List<HistoryEntry>, cardio: List<CardioSavedActivity>, now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault()): TrainingWeekTotals {
        val start = now.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(zone).toInstant()
        val rows = activities(strength, cardio, now = now, zone = zone).filter { !it.occurredAt.isBefore(start) }
        val lifting = rows.filterIsInstance<TrainingActivity.Strength>().map { it.workout }
        fun total(sport: CardioSport): CardioWeekTotal {
            val sessions = rows.filterIsInstance<TrainingActivity.Cardio>().map { it.activity }.filter { it.session.sport == sport }
            return CardioWeekTotal(sessions.size, sessions.sumOf { it.metrics.distanceMeters }, sessions.sumOf { it.metrics.activeDurationMs })
        }
        return TrainingWeekTotals(lifting.size, lifting.sumOf { it.volume }, lifting.sumOf { it.duration.coerceAtLeast(0).toLong() * 1000 }, total(CardioSport.RUN), total(CardioSport.BIKE),
            rows.filterIsInstance<TrainingActivity.Cardio>().map { it.activity }.filter { it.session.sport !in setOf(CardioSport.RUN, CardioSport.BIKE) }.let { other ->
                CardioWeekTotal(other.size, other.sumOf { it.metrics.distanceMeters }, other.sumOf { it.metrics.activeDurationMs })
            })
    }
}
