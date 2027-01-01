package com.ironlog.app.ui.screens.cardio

import androidx.compose.runtime.*
import com.ironlog.app.data.export.RouteShareRedactor
import com.ironlog.app.domain.cardio.CardioTrackPoint
import com.ironlog.app.ui.components.map.MapCoordinate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal sealed interface CardioPrivateRoutePreview {
    data object Loading : CardioPrivateRoutePreview
    data class Ready(val segments: List<List<MapCoordinate>>) : CardioPrivateRoutePreview
    data class Failed(val message: String) : CardioPrivateRoutePreview
}

internal fun redactPrivateRoute(points: List<CardioTrackPoint>): List<List<MapCoordinate>> =
    RouteShareRedactor.redact(points).segments.map { segment ->
        segment.map { MapCoordinate(it.sample.latitude, it.sample.longitude) }
    }

/** Cache belongs to route evidence, independently of whether an export/share dialog is open. */
@Composable
internal fun rememberPrivateRoutePreview(
    points: List<CardioTrackPoint>,
    retry: Int = 0,
    redact: suspend (List<CardioTrackPoint>) -> List<List<MapCoordinate>> = { evidence -> redactPrivateRoute(evidence) },
): State<CardioPrivateRoutePreview> {
    // A replacement route owns a new state; a cancelled old producer cannot publish stale private geometry.
    val result = remember(points, retry) { mutableStateOf<CardioPrivateRoutePreview>(CardioPrivateRoutePreview.Loading) }
    LaunchedEffect(result) {
        result.value = try {
            CardioPrivateRoutePreview.Ready(withContext(Dispatchers.Default) { redact(points) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            CardioPrivateRoutePreview.Failed("Private route preview could not load. Try again.")
        }
    }
    return result
}
