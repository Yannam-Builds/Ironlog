package com.ironlog.app.widget

import androidx.core.graphics.createBitmap
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.ironlog.app.R
import com.ironlog.app.domain.cardio.CardioDistanceUnit
import com.ironlog.app.ui.screens.cardio.cardioDistance
import com.ironlog.app.util.formatWeightFromKg
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class BodyWeightWidget : GlanceAppWidget() {
    override val stateDefinition = WidgetStateDefinition
    override val sizeMode = SizeMode.Responsive(forgeWidgetSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appearance = WidgetAppearance.read(context)
        provideContent { BodyWeightWidgetContent(currentState(), appearance) }
    }
}

class TrainingSummaryWidget : GlanceAppWidget() {
    override val stateDefinition = WidgetStateDefinition
    override val sizeMode = SizeMode.Responsive(forgeWidgetSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appearance = WidgetAppearance.read(context)
        provideContent { TrainingSummaryWidgetContent(currentState(), appearance) }
    }
}

class BodyWeightWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BodyWeightWidget()
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        super.onUpdate(context, manager, ids)
        WidgetUpdateWorker.enqueueOneTime(context)
    }
}

class TrainingSummaryWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TrainingSummaryWidget()
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        super.onUpdate(context, manager, ids)
        WidgetUpdateWorker.enqueueOneTime(context)
    }
}

@Composable
internal fun BodyWeightWidgetContent(state: WidgetState, appearance: WidgetAppearance) {
    val context = LocalContext.current
    val size = LocalSize.current
    val weight = state.latestWeight
    val trend = remember(state.recentWeights) { weightSparklineWeights(state.recentWeights) }
    val chart = if (size.height >= 146.dp && weight != null) remember(trend) { weightSparkline(trend) } else null
    val wide = size.width >= 300.dp
    Column(widgetSurface(context, "BodyWeight", size.height <= 164.dp), verticalAlignment = Alignment.CenterVertically) {
        MetricsHeader("Body weight", state, appearance)
        Spacer(GlanceModifier.height(8.dp))
        if (weight == null) {
            MetricValue("Log a weight")
            return@Column
        }
        if (wide && chart != null) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) { WeightReading(weight, state.weightUnit) }
                Spacer(GlanceModifier.width(8.dp))
                Column(GlanceModifier.defaultWeight()) { WeightChart(chart, trend, state.weightUnit, 44.dp) }
            }
        } else {
            WeightReading(weight, state.weightUnit)
            if (chart != null) {
                Spacer(GlanceModifier.height(8.dp))
                WeightChart(chart, trend, state.weightUnit, if (size.height >= 220.dp) 66.dp else 32.dp)
            }
        }
    }
}

@Composable
private fun WeightReading(point: WidgetWeightPoint, unit: String) {
    MetricValue(formatWeightFromKg(point.kilograms, unit), emphasized = true)
    val date = remember(point.epochMs) {
        DateTimeFormatter.ofPattern("d MMM").format(Instant.ofEpochMilli(point.epochMs).atZone(ZoneId.systemDefault()))
    }
    Text("Last logged $date", maxLines = 1, style = TextStyle(color = WidgetSecondary, fontSize = 11.sp))
}

@Composable
private fun WeightChart(
    chart: Bitmap,
    trend: List<WidgetWeightPoint>,
    unit: String,
    height: androidx.compose.ui.unit.Dp,
) {
    val delta = trend.last().kilograms - trend.first().kilograms
    val displayedDelta = com.ironlog.app.util.convertKgToUnit(kotlin.math.abs(delta), unit)
    val change = if (displayedDelta == 0.0) "Steady" else
        (if (delta > 0) "+" else "−") + formatWeightFromKg(kotlin.math.abs(delta), unit)
    Column(
        GlanceModifier.fillMaxWidth()
            .background(ImageProvider(R.drawable.widget_inset), ContentScale.FillBounds)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Image(ImageProvider(chart), "Body weight trend over the last 30 days",
            modifier = GlanceModifier.fillMaxWidth().height(height), contentScale = ContentScale.FillBounds)
        Text("$change · 30 days", maxLines = 1, style = TextStyle(color = WidgetSecondary, fontSize = 10.sp))
    }
}

@Composable
internal fun TrainingSummaryWidgetContent(state: WidgetState, appearance: WidgetAppearance) {
    val context = LocalContext.current
    val size = LocalSize.current
    val stats = state.activitySummary
    val accent = ColorProvider(forgeWidgetAccent(state))
    val distanceUnit = if (state.distanceUnit == "MILES") CardioDistanceUnit.MILES else CardioDistanceUnit.KILOMETERS
    Column(widgetSurface(context, "Stats", size.height <= 224.dp), verticalAlignment = Alignment.CenterVertically) {
        MetricsHeader("Weekly activity", state, appearance)
        Spacer(GlanceModifier.height(4.dp))
        if (stats == null) {
            MetricValue("No summary yet")
        } else {
            Row(
                GlanceModifier.fillMaxWidth()
                    .background(ImageProvider(R.drawable.widget_inset), ContentScale.FillBounds)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Column(GlanceModifier.defaultWeight()) { MetricValue(stats.strengthCount.toString(), "Strength") }
                Column(GlanceModifier.defaultWeight()) { MetricValue(stats.cardioCount.toString(), "Cardio") }
                if (size.width >= 220.dp) {
                    Column(GlanceModifier.defaultWeight()) { MetricValue(stats.activeMinutes.toString(), "Active min", emphasized = true) }
                }
            }
            if (size.height >= 146.dp) {
                Spacer(GlanceModifier.height(8.dp))
                ActivityDetail("Lifted", formatWeightFromKg(stats.strengthVolumeKg, state.weightUnit))
                ActivityDetail("Run / bike", "${cardioDistance(stats.runMeters, distanceUnit)} / ${cardioDistance(stats.bikeMeters, distanceUnit)}")
            }
            if (size.height >= 200.dp && size.width >= 176.dp) {
                Spacer(GlanceModifier.height(8.dp))
                Text("Strength days", maxLines = 1, style = TextStyle(color = WidgetSecondary, fontSize = 11.sp))
                TrainingWeek(state, accent, topGap = 4.dp)
            }
        }
    }
}

@Composable
private fun MetricsHeader(label: String, state: WidgetState, appearance: WidgetAppearance) {
    val artwork = ForgeFoxWidgetAssets.artworkFor(state.visualState, appearance)
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        WidgetLabel(label, GlanceModifier.defaultWeight())
        if (artwork != null && LocalSize.current.height >= 240.dp) Mascot(artwork, GlanceModifier.size(30.dp))
    }
}

@Composable
private fun MetricValue(value: String, label: String? = null, emphasized: Boolean = false) {
    Text(value, maxLines = 1, style = TextStyle(
        color = WidgetInk,
        fontSize = if (emphasized) 25.sp else 21.sp,
        fontWeight = FontWeight.Bold,
    ))
    if (label != null) Text(label, maxLines = 1, style = TextStyle(color = WidgetSecondary, fontSize = 11.sp))
}

@Composable
private fun ActivityDetail(label: String, value: String) {
    Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = GlanceModifier.defaultWeight(), maxLines = 1,
            style = TextStyle(color = WidgetSecondary, fontSize = 11.sp))
        Text(value, maxLines = 1, style = TextStyle(color = WidgetInk, fontSize = 11.sp))
    }
}

internal fun weightSparklineWeights(weights: List<WidgetWeightPoint>): List<WidgetWeightPoint> =
    weights.filter { it.kilograms.isFinite() && it.kilograms > 0.0 }
        .sortedBy { it.epochMs }.distinctBy { it.epochMs }

private fun weightSparkline(weights: List<WidgetWeightPoint>): Bitmap? {
    val points = weightSparklineWeights(weights)
    if (points.size < 2) return null
    val bitmap = createBitmap(480, 116)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val minimum = points.minOf { it.kilograms }
    val maximum = points.maxOf { it.kilograms }
    val midpoint = (minimum + maximum) / 2.0
    val spread = (maximum - minimum).coerceAtLeast(0.5)
    val firstTime = points.first().epochMs
    val duration = (points.last().epochMs - firstTime).toDouble()
    paint.color = 0xFF49494F.toInt()
    paint.strokeWidth = 2f
    for (y in listOf(16f, 58f, 100f)) canvas.drawLine(8f, y, 472f, y, paint)
    val path = Path()
    var lastY = 58f
    points.forEachIndexed { index, point ->
        val x = 8f + 464f * ((point.epochMs - firstTime) / duration).toFloat()
        val y = 58f - 84f * ((point.kilograms - midpoint) / spread).toFloat()
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        lastY = y
    }
    val area = Path(path).apply {
        lineTo(472f, 108f)
        lineTo(8f, 108f)
        close()
    }
    paint.style = Paint.Style.FILL
    paint.color = 0x249A9DFF
    canvas.drawPath(area, paint)
    paint.color = 0xFF9A9DFF.toInt()
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 4f
    paint.strokeJoin = Paint.Join.ROUND
    paint.strokeCap = Paint.Cap.ROUND
    canvas.drawPath(path, paint)
    paint.style = Paint.Style.FILL
    paint.color = 0xFFDDDFFF.toInt()
    canvas.drawCircle(472f, lastY, 5f, paint)
    return bitmap
}
