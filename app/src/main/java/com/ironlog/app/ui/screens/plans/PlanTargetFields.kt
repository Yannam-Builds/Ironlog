package com.ironlog.app.ui.screens.plans

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.theme.appSpacedBy

/** A real Row distributes fractional pixels; a wrapping flow can move Rest onto another line. */
@Composable
internal fun PlanTargetFields(
    sets: @Composable (Modifier) -> Unit,
    reps: @Composable (Modifier) -> Unit,
    rest: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.3f) {
            Column(verticalArrangement = appSpacedBy(8.dp)) {
                sets(Modifier.fillMaxWidth())
                reps(Modifier.fillMaxWidth())
                rest(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = appSpacedBy(8.dp)) {
                sets(Modifier.weight(1f))
                reps(Modifier.weight(1.2f))
                rest(Modifier.weight(1f))
            }
        }
    }
}
