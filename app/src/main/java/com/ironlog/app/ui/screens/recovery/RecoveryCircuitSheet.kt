package com.ironlog.app.ui.screens.recovery

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedCard
import com.ironlog.app.ui.theme.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.ironlog.app.data.repository.RecoveryCircuitResult
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ironlog.app.R

data class RecoveryCircuit(
    val id: String,
    val name: String,
    val category: String,  // "Push", "Pull", "Core", "Full Body"
    val exercises: List<String>,
    val instructions: String,
)

internal val RECOVERY_CIRCUITS = listOf(
    RecoveryCircuit(
        id = "push_basic",
        name = "Shoulder mobility",
        category = "Push",
        exercises = listOf("60 sec relaxed shoulder circles", "5 gentle wall slides", "30 sec comfortable chest opening per side"),
        instructions = "One easy round. Stay in a comfortable range; rest as needed.",
    ),
    RecoveryCircuit(
        id = "pull_basic",
        name = "Back mobility",
        category = "Pull",
        exercises = listOf("5 slow cat-cow movements", "5 comfortable seated trunk rotations per side", "30 sec relaxed child’s pose (optional)"),
        instructions = "One easy round. Skip positions that cause discomfort.",
    ),
    RecoveryCircuit(
        id = "core_basic",
        name = "Gentle trunk mobility",
        category = "Core",
        exercises = listOf("60 sec relaxed diaphragmatic breathing", "5 gentle pelvic tilts", "5 comfortable side bends per side"),
        instructions = "One easy round. Breathe normally; avoid straining.",
    ),
    RecoveryCircuit(
        id = "fullbody_basic",
        name = "Easy active recovery",
        category = "Full Body",
        exercises = listOf("5 min easy walk at conversational pace", "30 sec gentle ankle circles per side", "5 comfortable supported hip circles per side"),
        instructions = "One easy round. Keep effort light; rest whenever needed.",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecoveryCircuitSheet(
    onDismiss: () -> Unit,
    onComplete: suspend (circuitId: String) -> RecoveryCircuitResult,
) {
    val c = com.ironlog.app.ui.context.useTheme()
    var selected: RecoveryCircuit? by remember { mutableStateOf(null) }
    var confirmed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheetState,
        containerColor = c.card,
        contentColor = c.text,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .background(c.card)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.recovery_circuit_emblem),
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    contentScale = ContentScale.Fit,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Recovery Circuit",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (confirmed) "Circuit in progress" else "Choose gentle movement",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                "Move gently within a comfortable range. Stop if movement causes pain; these routines are not injury treatment.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.subtext,
            )

            Text("XP eligibility: once per current week, only when you are exactly one credited session below your weekly goal. Completing a routine does not guarantee XP.", color = c.subtext)

            if (!confirmed) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(RECOVERY_CIRCUITS, key = { it.id }) { circuit ->
                        val isSelected = selected?.id == circuit.id
                        OutlinedCard(
                            onClick = { selected = circuit },
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.CardDefaults.outlinedCardColors(containerColor = c.surface, contentColor = c.text),
                            border = if (isSelected)
                                BorderStroke(2.dp, c.accent)
                            else
                                BorderStroke(1.dp, c.cardBorder),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(circuit.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text(circuit.category, style = MaterialTheme.typography.labelSmall,
                                        color = c.accent)
                                }
                                circuit.exercises.forEach { ex ->
                                    Text("• $ex", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(circuit.instructions, style = MaterialTheme.typography.labelSmall, color = c.subtext)
                            }
                        }
                    }
                }

                Button(
                    onClick = { if (selected != null) confirmed = true },
                    enabled = selected != null,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.bg),
                ) {
                    Text("Start Circuit")
                }
            } else {
                val circuit = selected!!
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item { Text("Complete this circuit:", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                    items(circuit.exercises) { ex ->
                        Text("• $ex", style = MaterialTheme.typography.bodyMedium)
                    }
                    item {
                        Text(circuit.instructions, style = MaterialTheme.typography.bodySmall,
                            color = c.subtext)
                    }
                }

                Button(
                    enabled = !saving,
                    onClick = {
                        if (saving) return@Button
                        saving = true
                        scope.launch {
                            try {
                                when (onComplete(circuit.id)) {
                                    RecoveryCircuitResult.RECORDED -> onDismiss()
                                    RecoveryCircuitResult.ALREADY_RECORDED -> saveMessage = "This week's recovery proof is already saved. No extra XP was added."
                                    RecoveryCircuitResult.INELIGIBLE -> saveMessage = "No XP added. Recovery proof is available once per current week, when you are exactly one credited session below your weekly goal."
                                }
                            } catch (error: Exception) {
                                if (error is kotlinx.coroutines.CancellationException) throw error
                                saveMessage = "Could not save recovery proof. Please try again."
                            } finally { saving = false }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                ) {
                    Text(if (saving) "Saving…" else "Complete & check proof eligibility")
                }
                saveMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

                TextButton(enabled = !saving, onClick = { confirmed = false; saveMessage = null }, modifier = Modifier.fillMaxWidth()) {
                    Text("Choose a different circuit")
                }
            }
        }
    }
}

