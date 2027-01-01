package com.ironlog.app.ui.screens.cardio

import com.ironlog.app.util.formatVolumeFromKg
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.*
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.CancellationException

data class CardioHistoryState(val activities: List<CardioSavedActivity> = emptyList(), val error: String? = null)

@Composable
fun rememberCardioHistory(): State<CardioHistoryState> = produceState(CardioHistoryState()) {
    try {
        observeEntityChanges({ ObjectBox.store }, CardioSessionEntity::class.java).collect {
            value = CardioHistoryState(CardioRepository().completed())
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (failure: Exception) { value = value.copy(error = "Cardio history could not load: ${failure.message}") }
}

@Composable
fun CardioHistoryCard(activity: CardioSavedActivity, onOpen: (String) -> Unit) {
    val c = useTheme()
    val settings = remember { SettingsRepository() }
    val unit by remember { settings.observeCardioDistanceUnit() }.collectAsStateWithLifecycle(CardioDistanceUnit.KILOMETERS)
    Surface(color = c.card, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().clickable { onOpen(activity.session.sessionUid) }) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(activity.title.ifBlank { activity.session.sport.displayName }, color = c.text, fontSize = 20.sp)
            Text("${if (!activity.session.sport.isOutdoor && activity.metrics.distanceMeters == 0.0) "Distance not entered" else cardioDistance(activity.metrics.distanceMeters, unit)} · Active ${cardioTime(activity.metrics.activeDurationMs)}", color = c.accent)
            activity.session.startedAt?.let { Text(java.time.Instant.ofEpochMilli(it.timestampEpochMs).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM · HH:mm")), color = c.muted) }
        }
    }
}

@Composable
fun TrainingWeekCard(strength: List<HistoryEntry>, weightUnit: String) {
    val c = useTheme()
    val settings = remember { SettingsRepository() }
    val unit by remember { settings.observeCardioDistanceUnit() }.collectAsStateWithLifecycle(CardioDistanceUnit.KILOMETERS)
    val cardio by rememberCardioHistory()
    val now by com.ironlog.app.ui.state.rememberPresentationTime()
    val totals = remember(strength, cardio.activities, now) { TrainingTimelinePolicy.weekly(strength, cardio.activities, java.time.Instant.ofEpochMilli(now)) }
    Surface(color = c.card, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("This week’s training", color = c.text, fontSize = 16.sp)
            Text(weeklyStrengthText(totals.strengthCount, totals.strengthVolumeKg, weightUnit), color = c.subtext)
            Text("Run · ${totals.run.count} ${if (totals.run.count == 1) "activity" else "activities"} · ${cardioDistance(totals.run.distanceMeters, unit)} · ${cardioTime(totals.run.activeDurationMs)}", color = c.subtext)
            Text("Bike · ${totals.bike.count} ${if (totals.bike.count == 1) "activity" else "activities"} · ${cardioDistance(totals.bike.distanceMeters, unit)} · ${cardioTime(totals.bike.activeDurationMs)}", color = c.subtext)
            Text("Walk & indoor · ${totals.otherCardio.count} ${if (totals.otherCardio.count == 1) "activity" else "activities"} · ${cardioTime(totals.otherCardio.activeDurationMs)}", color = c.subtext)
            Text("Total active time · ${totals.combinedActiveMinutes} min", color = c.subtext)
            cardio.error?.let { Text(it, color = c.danger) }
        }
    }
}

internal fun weeklyStrengthText(count: Int, volumeKg: Double, weightUnit: String): String {
    val sessions = if (count == 1) "1 session" else "$count sessions"
    return "Strength · $sessions · ${formatVolumeFromKg(volumeKg, weightUnit)}"
}
