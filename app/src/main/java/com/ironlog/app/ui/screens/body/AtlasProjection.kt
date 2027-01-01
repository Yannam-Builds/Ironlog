package com.ironlog.app.ui.screens.body

import com.ironlog.app.domain.intelligence.BODY_RECOVERY_GROUPS
import org.json.JSONObject

/** A surface may share a training group with other surfaces, or have no model at all. */
internal data class AtlasMuscle(
    val id: String,
    val label: String,
    val detail: String,
    val key: String?,
    val group: String,
    val yaw: Int,
) {
    val evidenceLabel: String?
        get() = BODY_REGIONS.firstOrNull { it.key == key }?.label

    fun estimate(readiness: Map<String, Double>) = key?.let(readiness::get)
    fun summary(readiness: Map<String, Double>, flagged: Set<String>): String {
        if (key == null) return "No independent workload estimate"
        val status = when {
            key in flagged -> "Pain flagged"
            else -> estimate(readiness)?.let { "${(it * 100).toInt()}% estimated readiness" } ?: "No data"
        }
        // Keep group-level evidence explicit even when the selected surface is much smaller.
        return if (key != id) "$evidenceLabel · $status" else status
    }
}

internal data class AtlasContour(val muscle: AtlasMuscle?, val side: String?, val path: String, val outline: Boolean)

internal data class AtlasProjection(
    val muscles: Map<String, AtlasMuscle>,
    val front: List<AtlasContour>,
    val back: List<AtlasContour>,
)

internal fun parseAtlasProjection(raw: String): AtlasProjection {
    val root = JSONObject(raw)
    require(root.getInt("version") == 1)
    val rows = root.getJSONArray("muscles")
    val muscles = (0 until rows.length()).associate { i ->
        val row = rows.getJSONObject(i)
        val id = row.getString("id")
        val key = if (row.isNull("key")) null else row.getString("key")
        require(id.isNotBlank() && (key == null || key in BODY_RECOVERY_GROUPS))
        id to AtlasMuscle(id, row.getString("label"), row.getString("detail"), key,
            row.getString("group"), row.getInt("yaw"))
    }
    require(muscles.isNotEmpty() && muscles.size == rows.length())
    fun read(view: String): List<AtlasContour> {
        val paths = root.getJSONArray(view)
        return (0 until paths.length()).map { i ->
            val part = paths.getJSONObject(i)
            val id = part.getString("id")
            val muscle = if (id == "detail" || id == "outline") null else muscles.getValue(id)
            val side = muscle?.let { part.getString("side").also { require(it == "left" || it == "right") } }
            require((id == "outline") == (i == 0))
            AtlasContour(muscle, side, part.getString("path"), id == "outline")
        }
    }
    return AtlasProjection(muscles, read("front"), read("back"))
}
