package com.ironlog.app.ui.components.map

import com.ironlog.app.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

/** Map layers the owner can pick from the Strava-style layers button. AUTO follows the app theme. */
enum class CardioMapLayer(val label: String) {
    AUTO("Standard"), LIGHT("Light"), DARK("Dark"), TERRAIN("Terrain"), SATELLITE("Satellite");
    /** Whether tiles under the route are dark, so overlays pick contrasting colours. */
    fun darkTiles(appDark: Boolean): Boolean = when (this) {
        DARK, SATELLITE -> true
        LIGHT -> false
        // Terrain follows the app theme like Standard; dark relief uses light highlights instead of black shadows.
        AUTO, TERRAIN -> appDark
    }
}

/** Public, production-authorized configuration; no account or secret is required. */
object MapProviderConfig {
    fun styleUrl(dark: Boolean): String = if (dark) BuildConfig.CARDIO_MAP_DARK_STYLE else BuildConfig.CARDIO_MAP_LIGHT_STYLE
    const val attribution = "OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors"
    /** Minimum on-map credit when MapLibre's own attribution control is hidden (OpenFreeMap terms). */
    const val compactAttribution = "OpenFreeMap © OpenMapTiles © OpenStreetMap"

    /** Same Mapterhorn DEM the 3D replay uses; terrarium-encoded 512 px WebP tiles. */
    const val terrainTiles = "https://tiles.mapterhorn.com/{z}/{x}/{y}.webp"
    /** Regional archives include finer detail; retain global fallback where it is not available. */
    const val terrainMaxZoom = 17f
    const val terrainFallbackZoom = 12f
    const val terrainAttribution = "Terrain © Mapterhorn contributors"

    /** Esri World Imagery. Licence check needed before any public release (see the session report). */
    const val satelliteTiles = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
    const val satelliteAttribution = "Imagery © Esri, Maxar, Earthstar Geographics"

    fun satelliteStyleJson(): String = JSONObject()
        .put("version", 8)
        .put("sources", JSONObject().put("satellite", JSONObject()
            .put("type", "raster").put("tiles", JSONArray().put(satelliteTiles))
            .put("tileSize", 256).put("maxzoom", 19).put("attribution", satelliteAttribution)))
        .put("layers", JSONArray()
            .put(JSONObject().put("id", "satellite-bg").put("type", "background")
                .put("paint", JSONObject().put("background-color", "#0B0F14")))
            .put(JSONObject().put("id", "satellite").put("type", "raster").put("source", "satellite")))
        .toString()

    /** Credits for whichever layer is showing; listed under Map options, Map credits. */
    fun credits(layer: CardioMapLayer): List<String> = when (layer) {
        CardioMapLayer.SATELLITE -> listOf(satelliteAttribution)
        CardioMapLayer.TERRAIN -> listOf(attribution, terrainAttribution)
        else -> listOf(attribution)
    }
}
