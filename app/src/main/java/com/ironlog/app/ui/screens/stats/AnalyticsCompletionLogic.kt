package com.ironlog.app.ui.screens.stats

import com.ironlog.app.domain.gamification.parseHistoryInstant
import com.ironlog.app.domain.intelligence.resolveContribution
import com.ironlog.app.domain.training.PersonalBestPolicy
import com.ironlog.app.domain.training.TrainingSetPolicy
import com.ironlog.app.ui.model.ChartPoint
import com.ironlog.app.ui.model.HistoryEntry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields

internal fun actualWorkingSetCount(history: List<HistoryEntry>): Int = history.sumOf { session ->
    session.exercises.sumOf { ex -> ex.sets.count { TrainingSetPolicy.isValidWorkingSet(ex, it) } }
}

// A plan contains training days, not a dated program duration. Retain the existing six-cycle
// lookback convention and expose its day count; never imply these are the athlete's plan dates.
internal fun programAnalyticsDays(planDayCount: Int): Int =
    (if (planDayCount >= 3) planDayCount * 6 else 42).coerceAtLeast(28)

/** Non-overlapping local-day windows, including today, with one shared comparison duration. */
internal fun analyticsWindows(history: List<HistoryEntry>, days: Int, week: Boolean,
    now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Pair<List<HistoryEntry>, List<HistoryEntry>> {
    val today = now.atZone(zone).toLocalDate()
    val start = if (week) today.with(WeekFields.ISO.dayOfWeek(),1L) else today.minusDays(days.toLong()-1)
    val span = ChronoUnit.DAYS.between(start,today)+1
    val previousStart = start.minusDays(span)
    val valid = history.mapNotNull { h -> parseHistoryInstant(h.date,zone)?.takeUnless { it.isAfter(now) }?.let { h to it.atZone(zone).toLocalDate() } }
    return valid.filter { !it.second.isBefore(start) }.map { it.first } to
        valid.filter { !it.second.isBefore(previousStart) && it.second.isBefore(start) }.map { it.first }
}

internal fun analyticsBalance(push: Int,pull: Int,legs: Int): Triple<Int,Int,Int> {
    val total=push+pull+legs
    if(total<=0) return Triple(0,0,0)
    val p=push*100/total
    val q=pull*100/total
    return Triple(p,q,100-p-q)
}

/** Performed working sets and external-load volume, rather than attributed muscle fractions. */
internal fun muscleDrillExercises(history: List<HistoryEntry>, muscle: String): List<Triple<String,Int,Double>> {
    val rows=linkedMapOf<String,Triple<String,Int,Double>>()
    history.forEach { session -> session.exercises.forEach { ex ->
        if ((resolveContribution(ex)[muscle] ?: 0.0) >= .05) {
            val count=ex.sets.count { TrainingSetPolicy.isValidWorkingSet(ex,it) }
            if(count>0) {
                val key=ex.exerciseId.ifBlank { ex.name.trim().lowercase(java.util.Locale.ROOT)+"|"+ex.equipment.orEmpty()+"|"+ex.trackingType.orEmpty() }
                val previous=rows[key]
                rows[key]=Triple(ex.name,(previous?.second ?: 0)+count,
                    (previous?.third ?: 0.0)+ex.sets.sumOf { TrainingSetPolicy.externalLoadVolume(ex,it) })
            }
        }
    } }
    return rows.values.sortedByDescending { it.second }
}

internal fun boundedChartControlY(y: Float,pad: Float,baseline: Float): Float = y.coerceIn(pad,baseline)

internal fun analyticsSessionChart(history: List<HistoryEntry>, range: String,
    now: Instant = Instant.now(),zone: ZoneId = ZoneId.systemDefault()): List<ChartPoint> {
    val today=now.atZone(zone).toLocalDate()
    val dates=history.mapNotNull { parseHistoryInstant(it.date,zone)?.takeUnless { date -> date.isAfter(now) }?.atZone(zone)?.toLocalDate() }
    val counts=dates.groupingBy { it }.eachCount()
    val days=when(range) { "30D"->30; "90D"->90; "All"-> dates.minOrNull()?.let { (ChronoUnit.DAYS.between(it,today)+1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() } ?: return emptyList(); else->14 }
    val start=today.minusDays(days.toLong()-1)
    // Bound all-time output and aggregate by bucket without walking every historical calendar day.
    val step=if(range=="All") ((days.toLong()+29)/30).toInt().coerceAtLeast(1) else 1
    val bucketCount=((days.toLong()+step-1)/step).toInt()
    val buckets=IntArray(bucketCount)
    counts.forEach { (date,count) -> val index=ChronoUnit.DAYS.between(start,date)/step
        if(!date.isBefore(start) && index in 0 until bucketCount) buckets[index.toInt()]+=count }
    val formatter=DateTimeFormatter.ofPattern("dd/MM")
    return buckets.mapIndexed { index,value -> ChartPoint(value,
        if(index in setOf(0,bucketCount/2,bucketCount-1)) start.plusDays(index.toLong()*step).format(formatter) else "") }
}

internal val REP_RECORD_COUNTS=listOf(1,2,3,5,8,10,12,15)
internal data class AchievedRepRecord(val reps: Int,val weightKg: Double,val occurredAt: Instant,val equipment: String)

/** Exact achieved reps only. Different equipment remains separate; no estimated RM ladder. */
internal fun achievedRepRecords(history: List<HistoryEntry>, exerciseName: String,resetAt: Instant?=null,
    now: Instant=Instant.now(),zone: ZoneId=ZoneId.systemDefault()): List<AchievedRepRecord> = history.flatMap { session ->
    val sessionAt=parseHistoryInstant(session.date,zone)
    if(sessionAt==null || sessionAt.isAfter(now)) return@flatMap emptyList()
    session.exercises.filter { it.name.trim().equals(exerciseName.trim(),true) }.flatMap { ex -> ex.sets.mapNotNull { set ->
        val occurredAt=PersonalBestPolicy.occurredAt(set,session.date,zone) ?: return@mapNotNull null
        // Same eligibility as e1RM: ordinary external-load reps, never assistance/BW/timed data.
        if(occurredAt.isAfter(now) || !PersonalBestPolicy.isAfterReset(set,session.date,resetAt,zone) ||
            TrainingSetPolicy.estimatedOneRm(ex,set)==null || set.reps != set.reps.toInt().toDouble() || set.reps.toInt() !in REP_RECORD_COUNTS) return@mapNotNull null
        AchievedRepRecord(set.reps.toInt(),set.weight,occurredAt,ex.equipment?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty().ifBlank { "Unspecified equipment" })
    } }
}.groupBy { it.reps to it.equipment }.values.map { records ->
    records.sortedWith(compareByDescending<AchievedRepRecord> { it.weightKg }.thenBy { it.occurredAt }).first()
}.sortedWith(compareBy<AchievedRepRecord> { it.reps }.thenBy { it.equipment })
