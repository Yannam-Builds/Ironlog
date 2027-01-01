package com.ironlog.app.ui.components.map

import androidx.core.graphics.createBitmap
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.expressions.Expression

internal object RouteMapLayers {
    private val ids = listOf("ironlog-route", "ironlog-halo", "ironlog-start", "ironlog-end", "ironlog-position", "ironlog-splits", "ironlog-facing")
    private fun coordinate(point: MapCoordinate) = JSONArray().put(point.longitude).put(point.latitude)
    private fun collection(features: List<JSONObject>) = JSONObject().put("type", "FeatureCollection")
        .put("features", JSONArray(features)).toString()
    private fun feature(type: String, coordinates: JSONArray) = JSONObject().put("type", "Feature")
        .put("properties", JSONObject()).put("geometry", JSONObject().put("type", type).put("coordinates", coordinates))
    private fun point(point: MapCoordinate?) = collection(listOfNotNull(point?.takeIf { it.valid }?.let {
        feature("Point", coordinate(it))
    }))

    /** Owner-picked "Terrain" layer: Mapterhorn hillshade under roads and labels, like Strava's terrain map. */
    fun installTerrain(style: Style, dark: Boolean, maxZoom: Float = MapProviderConfig.terrainMaxZoom): org.maplibre.android.style.sources.TileSet {
        val tiles = org.maplibre.android.style.sources.TileSet("2.2.0", MapProviderConfig.terrainTiles).apply {
            encoding = "terrarium"; this.maxZoom = maxZoom; attribution = MapProviderConfig.terrainAttribution
        }
        style.addSource(org.maplibre.android.style.sources.RasterDemSource("ironlog-dem", tiles, 512))
        val hillshade = org.maplibre.android.style.layers.HillshadeLayer("ironlog-hillshade", "ironlog-dem").withProperties(
            hillshadeExaggeration(Expression.interpolate(Expression.linear(), Expression.zoom(),
                Expression.stop(10, .42f), Expression.stop(14, .28f), Expression.stop(17, .10f), Expression.stop(19, 0f))),
            hillshadeShadowColor(arrayOf(if (dark) "rgba(0,0,0,0.55)" else "#716655")),
            hillshadeHighlightColor(arrayOf(if (dark) "rgba(150,172,196,0.28)" else "#FFFFFF")),
            hillshadeAccentColor(if (dark) "#2A3542" else "#5C4A2E"))
        // Shade the land, not the labels: slot it under the first road/building/symbol layer the provider ships.
        val anchor = style.layers.firstOrNull { layer ->
            layer is SymbolLayer || listOf("road", "highway", "tunnel", "bridge", "building").any { layer.id.contains(it) }
        }?.id
        if (anchor != null) style.addLayerBelow(hillshade, anchor) else style.addLayer(hillshade)
        return tiles
    }

    fun fallbackTerrain(style: Style, dark: Boolean): org.maplibre.android.style.sources.TileSet {
        style.removeLayer("ironlog-hillshade")
        style.removeSource("ironlog-dem")
        return installTerrain(style, dark, MapProviderConfig.terrainFallbackZoom)
    }

    /** Live recolour without reloading tiles. */
    fun setRouteColor(style: Style, hex: String) {
        style.getLayerAs<LineLayer>("ironlog-route-line")?.setProperties(lineColor(hex))
    }

    fun install(style: Style, dark: Boolean, routeColor: String? = null) {
        // Adapted from ShiftCamp RideMap.improveNightLabels: keep provider labels readable.
        if (dark) style.layers.filterIsInstance<SymbolLayer>().forEach { layer ->
            layer.setProperties(textColor("#E8F0F6"), textHaloColor("#0C1822"), textHaloWidth(1.5f))
        }
        ids.forEach { style.addSource(GeoJsonSource(it, collection(emptyList()))) }
        style.addLayer(FillLayer("ironlog-halo-fill", "ironlog-halo").withProperties(fillColor("#3A9DFF"), fillOpacity(0.18f)))
        style.addLayer(LineLayer("ironlog-route-outline", "ironlog-route").withProperties(
            lineColor(if (dark) "#161616" else "#FFFFFF"), lineWidth(8f), lineJoin("round"), lineCap("round")))
        style.addLayer(LineLayer("ironlog-route-line", "ironlog-route").withProperties(
            lineColor(routeColor ?: if (dark) "#FFC470" else "#C94315"), lineWidth(4f), lineJoin("round"), lineCap("round")))
        listOf("ironlog-start" to "#21A875", "ironlog-end" to "#E45555", "ironlog-position" to "#238CE7", "ironlog-splits" to "#D49B31").forEach { (id, color) ->
            style.addLayer(CircleLayer("$id-dot", id).withProperties(circleColor(color), circleRadius(7f),
                circleStrokeColor("#FFFFFF"), circleStrokeWidth(2f)))
        }
        installFacing(style)
    }

    /** Facing is true-north compass direction, never inferred from a stationary GPS course. */
    private fun installFacing(style: Style) {
        val bitmap = createBitmap(64, 64)
        val canvas = android.graphics.Canvas(bitmap)
        val path = android.graphics.Path().apply {
            moveTo(32f, 4f); lineTo(7f, 55f); lineTo(32f, 44f); lineTo(57f, 55f); close()
        }
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.WHITE; paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = 5f
        canvas.drawPath(path, paint)
        paint.color = android.graphics.Color.rgb(35, 140, 231); paint.style = android.graphics.Paint.Style.FILL
        canvas.drawPath(path, paint)
        style.addImage("ironlog-facing-arrow", bitmap)
        bitmap.recycle()
        style.addLayer(SymbolLayer("ironlog-facing-symbol", "ironlog-facing").withProperties(
            iconImage("ironlog-facing-arrow"), iconSize(.55f), iconAllowOverlap(true), iconIgnorePlacement(true),
            iconRotationAlignment("map"), iconRotate(org.maplibre.android.style.expressions.Expression.get("bearing"))))
    }

    fun updateFacing(style: Style, position: MapCoordinate?, bearing: Double?, current: Boolean = true) {
        val arrow = current && position?.valid == true && bearing?.isFinite() == true
        val features = if (arrow) listOf(
            feature("Point", coordinate(requireNotNull(position))).put("properties", JSONObject().put("bearing", bearing))) else emptyList()
        style.getSourceAs<GeoJsonSource>("ironlog-facing")?.setGeoJson(collection(features))
        style.getLayerAs<CircleLayer>("ironlog-position-dot")?.setProperties(circleOpacity(if (arrow) 0f else if (current) 1f else .6f))
    }

    data class Geometry(val route: String, val start: String, val finish: String, val splits: String)

    fun prepare(segments: List<List<MapCoordinate>>, showRouteEndpoints: Boolean, splitMarkers: List<MapCoordinate>): Geometry {
        val rendered = RouteMapGeometry.renderSegments(segments)
        val retained = if (showRouteEndpoints) segments.asSequence().flatMap { it.asSequence() }.filter { it.valid } else emptySequence()
        // Privacy previews prohibit all full-route markers, even if a caller passes them accidentally.
        val splits = if (showRouteEndpoints) splitMarkers.filter { it.valid } else emptyList()
        return Geometry(collection(rendered.map { feature("LineString", JSONArray(it.map(::coordinate))) }),
            point(retained.firstOrNull()), point(retained.lastOrNull()),
            collection(splits.map { feature("Point", coordinate(it)) }))
    }

    fun updateRoute(style: Style, geometry: Geometry, previous: Geometry?) {
        if (previous?.route != geometry.route)
            style.getSourceAs<GeoJsonSource>("ironlog-route")?.setGeoJson(geometry.route)
        if (previous?.start != geometry.start)
            style.getSourceAs<GeoJsonSource>("ironlog-start")?.setGeoJson(geometry.start)
        if (previous?.finish != geometry.finish)
            style.getSourceAs<GeoJsonSource>("ironlog-end")?.setGeoJson(geometry.finish)
        if (previous?.splits != geometry.splits)
            style.getSourceAs<GeoJsonSource>("ironlog-splits")?.setGeoJson(geometry.splits)
    }

    fun updatePosition(style: Style, position: MapCoordinate?, accuracyMeters: Double?, current: Boolean) {
        style.getSourceAs<GeoJsonSource>("ironlog-position")?.setGeoJson(point(position))
        style.getLayerAs<CircleLayer>("ironlog-position-dot")?.setProperties(
            circleColor(if (current) "#238CE7" else "#7B8794"), circleOpacity(if (current) 1f else 0.6f))
        // Old accuracy described a past fix; it is not a present uncertainty estimate.
        val ring = position?.takeIf { current }?.let { RouteMapGeometry.accuracyRing(it, accuracyMeters ?: Double.NaN) }.orEmpty()
        style.getSourceAs<GeoJsonSource>("ironlog-halo")?.setGeoJson(collection(if (ring.isEmpty()) emptyList()
            else listOf(feature("Polygon", JSONArray().put(JSONArray(ring.map(::coordinate)))))))
    }
}
