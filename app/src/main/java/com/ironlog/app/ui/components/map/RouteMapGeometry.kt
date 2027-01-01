package com.ironlog.app.ui.components.map

import kotlin.math.*

/** Display-only coordinates. The recorder owns acceptance and metrics independently. */
data class MapCoordinate(val latitude: Double, val longitude: Double) {
    val valid: Boolean get() = latitude.isFinite() && longitude.isFinite() && latitude in -90.0..90.0 && longitude in -180.0..180.0
}
data class RouteMapBounds(val north: Double, val east: Double, val south: Double, val west: Double)

object RouteMapGeometry {
    /** Break invalid stretches and split crossings at ±180. Never join caller-owned continuity segments. */
    fun renderSegments(segments: List<List<MapCoordinate>>): List<List<MapCoordinate>> = buildList {
        segments.forEach { segment ->
            var line = mutableListOf<MapCoordinate>()
            fun flush() { if (line.size >= 2) add(line.toList()); line = mutableListOf() }
            segment.forEach pointLoop@ { point ->
                if (!point.valid) { flush(); return@pointLoop }
                val previous = line.lastOrNull()
                if (previous != null && abs(point.longitude - previous.longitude) > 180.0) {
                    val adjusted = point.longitude + if (point.longitude < previous.longitude) 360.0 else -360.0
                    if (adjusted == previous.longitude) {
                        line.add(point.copy(longitude = adjusted))
                        return@pointLoop
                    }
                    val edge = if (adjusted > previous.longitude) 180.0 else -180.0
                    val fraction = (edge - previous.longitude) / (adjusted - previous.longitude)
                    val latitude = previous.latitude + fraction * (point.latitude - previous.latitude)
                    line.add(MapCoordinate(latitude, edge))
                    flush()
                    line.add(MapCoordinate(latitude, -edge))
                }
                line.add(point)
            }
            flush()
        }
    }

    /** The complement of the largest empty longitude arc gives a compact camera envelope. */
    fun bounds(points: List<MapCoordinate>): RouteMapBounds? {
        val valid = points.filter { it.valid }
        if (valid.isEmpty()) return null
        val longitudes = valid.map { (it.longitude + 360.0) % 360.0 }.distinct().sorted()
        val gapIndex = longitudes.indices.maxBy { index ->
            val next = if (index == longitudes.lastIndex) longitudes[0] + 360.0 else longitudes[index + 1]
            next - longitudes[index]
        }
        var west = longitudes[(gapIndex + 1) % longitudes.size]
        var east = longitudes[gapIndex]
        if (east < west) east += 360.0
        if (west > 180.0) { west -= 360.0; east -= 360.0 }
        return RouteMapBounds(valid.maxOf { it.latitude }, east, valid.minOf { it.latitude }, west)
    }

    /** Camera-only minimum extent. Keep longitudes unwrapped around the compact dateline envelope. */
    fun fitBounds(points: List<MapCoordinate>, minimumMeters: Double = 250.0): RouteMapBounds? {
        require(minimumMeters.isFinite() && minimumMeters > 0)
        val raw = bounds(points) ?: return null
        val limit = 85.05112878 // Web Mercator limit
        val latitudeSpan = minimumMeters / 111_195.0
        val center = ((raw.north + raw.south) / 2).coerceIn(-limit + latitudeSpan / 2, limit - latitudeSpan / 2)
        val south = minOf(raw.south.coerceIn(-limit, limit), center - latitudeSpan / 2)
        val north = maxOf(raw.north.coerceIn(-limit, limit), center + latitudeSpan / 2)
        val longitudeSpan = (minimumMeters / (111_195.0 * cos(Math.toRadians(center)))).coerceAtMost(360.0)
        val longitudeCenter = (raw.east + raw.west) / 2
        return RouteMapBounds(north, maxOf(raw.east, longitudeCenter + longitudeSpan / 2),
            south, minOf(raw.west, longitudeCenter - longitudeSpan / 2))
    }

    fun accuracyRing(center: MapCoordinate, accuracyMeters: Double): List<MapCoordinate> {
        if (!center.valid || !accuracyMeters.isFinite() || accuracyMeters <= 0 || accuracyMeters > 10_000) return emptyList()
        val angular = accuracyMeters / 6_371_008.8
        val latitude = Math.toRadians(center.latitude)
        val longitude = Math.toRadians(center.longitude)
        val ring = (0 until 48).map { index ->
            val bearing = 2 * PI * index / 48
            val nextLat = asin(sin(latitude) * cos(angular) + cos(latitude) * sin(angular) * cos(bearing))
            val nextLon = longitude + atan2(sin(bearing) * sin(angular) * cos(latitude), cos(angular) - sin(latitude) * sin(nextLat))
            MapCoordinate(Math.toDegrees(nextLat), ((Math.toDegrees(nextLon) + 540) % 360) - 180)
        }
        return ring + ring.first()
    }
}
