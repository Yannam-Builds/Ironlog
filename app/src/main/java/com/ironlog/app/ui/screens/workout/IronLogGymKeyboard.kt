package com.ironlog.app.ui.screens.workout

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import java.math.BigDecimal

internal enum class GymInputField { LOAD, QUANTITY }
internal data class GymKeyboardTarget(val rowKey: String, val index: Int, val field: GymInputField)
internal data class GymEffort(val rpe: Double? = null, val rir: Int? = null)

internal fun gymEffortModes(mode: String): List<String> = when (mode.lowercase(java.util.Locale.ROOT)) {
    "both" -> listOf("RPE", "RIR")
    "rpe" -> listOf("RPE")
    "rir" -> listOf("RIR")
    else -> emptyList()
}

internal fun gymNumberKey(value: String, key: String, decimal: Boolean): String = when {
    key == "⌫" -> value.dropLast(1)
    key == "Clear" -> ""
    key == "." && decimal && '.' !in value -> value.ifBlank { "0" } + "."
    key.length == 1 && key[0].isDigit() -> if (value == "0") key else (value + key).take(12)
    else -> value
}

internal fun stepGymLoad(value: String, delta: Double): String {
    val load = value.ifBlank { "0" }.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return value
    val next = (load + delta).coerceAtLeast(0.0)
    if (!next.isFinite()) return value
    return BigDecimal.valueOf(next).stripTrailingZeros().toPlainString()
}

/** One measured footer; inputs remain ordinary accessible fields with their system IME disabled. */
@Composable
internal fun IronLogGymKeyboard(
    title: String, field: GymInputField, loadLabel: String, quantityLabel: String,
    value: String, effortMode: String, effort: GymEffort,
    onValue: (String) -> Unit, onEffort: (GymEffort) -> Unit,
    onNext: () -> Unit, onClose: () -> Unit, onPlateCalculator: (() -> Unit)?,
) {
    val c = useTheme()
    val maximumHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.60f
    Surface(color = c.card, tonalElevation = 4.dp) {
        Column(Modifier.fillMaxWidth().heightIn(max = maximumHeight).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${if (field == GymInputField.LOAD) loadLabel else quantityLabel} · $value", color = c.text,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { contentDescription = "$title, ${if (field == GymInputField.LOAD) loadLabel else quantityLabel}, $value" })
                onPlateCalculator?.let { open -> TextButton(onClick = open) { Text("Plates") } }
                TextButton(onClick = onClose) { Text("Close") }
            }
            if (field == GymInputField.LOAD && loadLabel != "DISTANCE (KM)") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(-2.5, -1.25, 1.25, 2.5).forEach { delta ->
                        OutlinedButton(onClick = { onValue(stepGymLoad(value, delta)) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
                            Text("${if (delta > 0) "+" else ""}$delta")
                        }
                    }
                }
            }
            val effortModes = gymEffortModes(effortMode)
            effortModes.forEach { mode ->
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val rpe = mode.equals("RPE", true)
                    Text(if (rpe) "RPE" else "RIR", color = c.subtext)
                    val values = if (rpe) (12..20).map { it / 2.0 } else (0..10).map(Int::toDouble)
                    values.forEach { item ->
                        FilterChip(selected = if (rpe) effort.rpe == item else effort.rir == item.toInt(),
                            onClick = { onEffort(if (rpe) effort.copy(rpe = item) else effort.copy(rir = item.toInt())) },
                            label = { Text(item.toString().removeSuffix(".0")) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                    TextButton(onClick = { onEffort(if (rpe) effort.copy(rpe = null) else effort.copy(rir = null)) }) { Text("Clear ${if (rpe) "RPE" else "RIR"}") }
                }
            }
            listOf(listOf("1", "2", "3", "⌫"), listOf("4", "5", "6", "Clear"), listOf("7", "8", "9", "."), listOf("0", "NEXT")).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { key ->
                        val decimal = field == GymInputField.LOAD
                        Button(onClick = { if (key == "NEXT") onNext() else onValue(gymNumberKey(value, key, decimal)) },
                            enabled = key != "." || decimal, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(
                                containerColor = if (key == "NEXT") c.accent else c.faint,
                                contentColor = if (key == "NEXT") c.textOnAccent else c.text,
                            )) { Text(if (key == "NEXT" && field == GymInputField.QUANTITY) "DONE" else key) }
                    }
                }
            }
        }
    }
}
