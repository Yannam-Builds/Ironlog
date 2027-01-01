package com.ironlog.app.ui.screens.cardio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.services.location.CardioRecordingService
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.data.objectbox.*
import com.ironlog.app.data.repository.*
import com.ironlog.app.domain.cardio.*
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.CancellationException
import java.util.UUID

@Composable
fun CardioHomeEntry(onOpen: (CardioSport, String) -> Unit, onResumeStrength: () -> Unit) {
    val c = useTheme()
    val service by CardioRecordingService.state.collectAsStateWithLifecycle()
    var active by remember { mutableStateOf<CardioSession?>(null) }
    var strengthActive by remember { mutableStateOf(false) }
    var indoorDialog by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            observeEntityChanges({ ObjectBox.store }, CardioSessionEntity::class.java, AppSettingEntity::class.java).collect {
                active = CardioRepository().active()
                strengthActive = !SettingsRepository().getActiveWorkoutId().isNullOrBlank()
                ready = true
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = "Cardio training could not load: ${failure.message}" }
    }
    Surface(color = c.card, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Cardio training", color = c.subtext, fontSize = 14.sp)
            error?.let { Text(it, color = c.danger) }
            active?.let { session ->
                Text("${session.sport.displayName} · ${if (service.ownerUid == session.sessionUid) session.status.name.lowercase() else "saved · tap to recover"}", color = c.text)
                Button(onClick = { onOpen(session.sport, session.sessionUid) }, modifier = Modifier.fillMaxWidth()) { Text("Return to activity") }
            }
            if (strengthActive) {
                Text("Finish or discard your strength session before starting cardio.", color = c.subtext)
                TextButton(onClick = onResumeStrength) { Text("Resume strength workout") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { onOpen(CardioSport.RUN, UUID.randomUUID().toString()) },
                    enabled = ready && active == null && !strengthActive, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Outlined.DirectionsRun, null); Spacer(Modifier.width(8.dp)); Text("Run")
                }
                OutlinedButton(onClick = { onOpen(CardioSport.BIKE, UUID.randomUUID().toString()) },
                    enabled = ready && active == null && !strengthActive, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Outlined.DirectionsBike, null); Spacer(Modifier.width(8.dp)); Text("Bike")
                }
            }
            OutlinedButton(onClick = { onOpen(CardioSport.WALK, UUID.randomUUID().toString()) },
                enabled = ready && active == null && !strengthActive, modifier = Modifier.fillMaxWidth()) { Text("Walk outdoors") }
            OutlinedButton(onClick = { indoorDialog = true }, enabled = ready && active == null && !strengthActive,
                modifier = Modifier.fillMaxWidth()) { Text("Log indoor cardio") }
        }
    }
    if (indoorDialog) IndoorCardioDialog(onDismiss = { indoorDialog = false }, onSaved = { sport, uid ->
        indoorDialog = false; onOpen(sport, uid)
    })
}
