package com.ironlog.app.ui.screens.body

import com.ironlog.app.domain.intelligence.RecoveryReadinessPolicy

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.theme.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class NamedAnatomyPiece(
    val id: Int, val key: String, val parent: String, val name: String, val evidenceKey: String?,
    val front: String, val back: String,
)

/** Named isolated structures. Bilateral views retain the separate source identities. */
internal fun parseNamedAnatomy(raw: String, includeBilateral: Boolean = false): List<NamedAnatomyPiece> {
    val root = JSONObject(raw)
    require(root.getString("format") == "ironlog_named_anatomy_v1")
    fun paths(side: String): Map<Int, String> {
        val rows = root.getJSONObject("views").getJSONObject(side).getJSONArray("isolated")
        return (0 until rows.length()).associate { index ->
            val row = rows.getJSONObject(index)
            require(row.getString("fillRule") == "evenOdd")
            row.getInt("pieceId") to row.getString("path")
        }
    }
    val front = paths("front")
    val back = paths("back")
    val registry = root.getJSONArray("pieces")
    return (0 until registry.length()).mapNotNull { index ->
        val piece = registry.getJSONObject(index)
        val id = piece.getInt("pieceId")
        if ((!includeBilateral && piece.optString("anatomicalSide") != "right") || id !in front || id !in back) null
        else NamedAnatomyPiece(id, piece.getString("muscleKey"), piece.getString("parentKey"),
            piece.getString("sourceName"), piece.optString("evidenceKey").takeIf { it.isNotBlank() && it != "null" },
            front.getValue(id), back.getValue(id))
    }.also { require(it.map { piece -> piece.id }.distinct().size == it.size) }
}

@Composable
internal fun NamedMuscleAnatomy(
    region: String, readiness: Map<String, Double>, surface: AtlasMuscle? = null,
) {
    val c = useTheme()
    val context = LocalContext.current.applicationContext
    val pieces by produceState<List<NamedAnatomyPiece>>(emptyList(), context) {
        value = withContext(Dispatchers.Default) {
            runCatching { context.assets.open("ironlog/anatomy/named_anatomy_v1.json").bufferedReader().use { parseNamedAnatomy(it.readText(), includeBilateral = true) } }
                .getOrDefault(emptyList())
        }
    }
    val skin by produceState<Pair<String, String>?>(null, context) {
        value = withContext(Dispatchers.Default) {
            runCatching { context.assets.open("ironlog/anatomy/named_anatomy_context_v1.json").bufferedReader().use {
                val views = JSONObject(it.readText()).getJSONObject("views")
                views.getJSONObject("front").getString("path") to views.getJSONObject("back").getString("path")
            } }.getOrNull()
        }
    }
    val choices = remember(pieces, region) { pieces.filter { it.key == region || it.parent == region }.distinctBy { it.key } }
    if (choices.isEmpty()) return
    // Resolve the tapped surface to its named source, never an unrelated first sibling.
    val initialKey = when (surface?.id) {
        "gastrocMedial" -> "gastrocnemiusMedial"
        "gastrocLateral" -> "gastrocnemiusLateral"
        "gluteMaximus" -> "gluteusMaximus"
        "gluteMedius" -> "gluteusMedius"
        "bicepsFemoris" -> "bicepsFemorisLong"
        else -> surface?.id ?: region
    }
    if (surface != null && choices.none { it.key == initialKey }) return
    var selectedKey by rememberSaveable(region, initialKey) { mutableStateOf(initialKey) }
    var back by rememberSaveable(region, initialKey) { mutableStateOf(kotlin.math.abs(surface?.yaw ?: 0) > 90) }
    var showSource by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.key == selectedKey } ?: choices.first()
    val drawing = remember(pieces, selected, back) {
        pieces.filter { it.key == selected.key }.map { piece ->
            BodyPathPiece(piece.evidenceKey ?: "", (if (back) piece.back else piece.front).toNormalizedPath().apply { fillType = PathFillType.EvenOdd })
        }
    }
    val contextDrawing = remember(pieces, selected, back) {
        pieces.filter { it.parent == selected.parent }.map { piece ->
            BodyPathPiece("", (if (back) piece.back else piece.front).toNormalizedPath().apply { fillType = PathFillType.EvenOdd })
        }
    }
    val skinPath = remember(skin, back) { skin?.let { (if (back) it.second else it.first).toNormalizedPath().apply { fillType = PathFillType.EvenOdd } } }
    val bounds = remember(drawing, contextDrawing) { computeTightViewBox(contextDrawing, padding = 45f) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Anatomy detail", color = c.accent)
        if (choices.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { choice ->
                FilterChip(selected = choice.id == selected.id, onClick = { selectedKey = choice.key },
                    label = { Text(namedAnatomyLabel(choice)) })
            }
        }
        Text(namedAnatomyLabel(selected), color = c.text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!back, { back = false }, label = { Text("Front view") })
            FilterChip(back, { back = true }, label = { Text("Back view") })
        }
        if (bounds != null) Canvas(Modifier.fillMaxWidth().height(260.dp).semantics {
            contentDescription = "${namedAnatomyLabel(selected)}, bilateral ${if (back) "posterior" else "anterior"} projection with neutral source-aligned skin and region context. Deep structures shown through surrounding anatomy."
        }) {
            val t = computeBodyTransform(size.width, size.height, bounds, verticalAnchor = VerticalAnchor.CENTER)
            clipRect {
                withTransform({
                    translate(t.offsetX - bounds.x * t.scale, t.offsetY - bounds.y * t.scale)
                    scale(t.scale, t.scale, pivot = Offset.Zero)
                }) {
                    skinPath?.let { drawPath(it, c.subtext.copy(alpha = 0.14f)) }
                    contextDrawing.forEach { drawPath(it.path, c.subtext.copy(alpha = 0.14f)) }
                    drawing.forEach { piece ->
                        val estimate = readiness[piece.region]
                        val color = when {
                            estimate == null -> c.accent
                            estimate >= RecoveryReadinessPolicy.READY / 100.0 -> c.success
                            estimate >= RecoveryReadinessPolicy.RECOVERING / 100.0 -> c.warning
                            else -> c.danger
                        }
                        drawPath(piece.path, color.copy(alpha = 0.75f))
                    }
                }
            }
        }
        val estimate = selected.evidenceKey?.let(readiness::get)
        Text(estimate?.let { "Modeled workload estimate: ${(it * 100).toInt()}% readiness. This is not a measurement of this muscle's recovery." }
            ?: "No independent workload estimate for this structure. The group estimate above is not assigned to its individual heads.", color = c.subtext)
        Text("Both sides are shown. Skin and the named region are neutral context at 14% opacity; deeper structures are shown through surrounding anatomy. Highlighting does not imply surface visibility.", color = c.muted)
        TextButton(onClick = { showSource = true }) { Text("Anatomy source · BodyParts3D") }
    }
    if (showSource) AlertDialog(onDismissRequest = { showSource = false },
        title = { Text("Anatomy source") },
        text = { Text("BodyParts3D © The Database Center for Life Science · CC BY 4.0. Orthographic adaptation by IronLog from release 20130619. Named source identities and contour coverage were checked; this is not a clinically validated or complete anatomical model. Outlines are quantized to approximately 1 mm.\n\nLicense: https://dbarchive.biosciencedbc.jp/en/bodyparts3d/lic.html") },
        confirmButton = { TextButton(onClick = { showSource = false }) { Text("Done") } })
}

/** Familiar muscle names first; technical names remain explicit for named subdivisions. */
internal fun namedAnatomyLabel(piece: NamedAnatomyPiece): String = when (piece.key) {
    "upperChest" -> "Upper Chest (Clavicular)"
    "midChest" -> "Mid Chest (Sternocostal)"
    "lowerChest" -> "Lower Chest (Abdominal)"
    "frontDelts" -> "Front Delts (Clavicular)"
    "sideDelts" -> "Side Delts (Acromial)"
    "rearDelts" -> "Rear Delts (Spinal)"
    "bicepsLong" -> "Biceps · Long Head"
    "bicepsShort" -> "Biceps · Short Head"
    "tricepsLong" -> "Triceps · Long Head"
    "tricepsLateral" -> "Triceps · Lateral Head"
    "tricepsMedial" -> "Triceps · Medial Head"
    else -> piece.name.replace(" of right ", " of ").replace(" of left ", " of ").replace("right ", "").replace("left ", "").replaceFirstChar { it.uppercase() }
}
