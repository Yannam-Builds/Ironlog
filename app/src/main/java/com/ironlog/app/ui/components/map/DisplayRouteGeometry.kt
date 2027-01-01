package com.ironlog.app.ui.components.map

/**
 * Retain each segment's endpoints and the extrema of consecutive windows. This limits GeoJSON
 * construction while keeping turns and route bounds visible. Replay and export use the original.
 */
internal fun reduceDisplayRoute(
    segments: List<List<MapCoordinate>>,
    budget: Int,
    checkCancelled: () -> Unit = {},
): List<List<MapCoordinate>> {
    require(budget >= 8)
    val count = segments.sumOf { it.size.toLong() }
    if (count <= budget) return segments
    val stride = (4L * count + budget - 1) / budget
    return segments.map { segment ->
        checkCancelled()
        if (segment.size <= stride + 2) segment
        else buildList {
            add(segment.first())
            var start = 1
            val last = segment.lastIndex
            while (start < last) {
                checkCancelled()
                val end = minOf(last.toLong(), start + stride).toInt()
                var south = start
                var north = start
                var west = start
                var east = start
                for (index in start + 1 until end) {
                    val position = segment[index]
                    if (position.latitude < segment[south].latitude) south = index
                    if (position.latitude > segment[north].latitude) north = index
                    if (position.longitude < segment[west].longitude) west = index
                    if (position.longitude > segment[east].longitude) east = index
                }
                intArrayOf(south, north, west, east).apply { sort() }.forEach { index ->
                    if (last() != segment[index]) add(segment[index])
                }
                start = end
            }
            add(segment.last())
        }
    }
}

internal fun displayRouteBudget(zoom: Double, overviewOnly: Boolean): Int = when {
    overviewOnly -> 512
    zoom >= 16.0 -> 10_000
    zoom >= 13.0 -> 4_000
    else -> 1_600
}
