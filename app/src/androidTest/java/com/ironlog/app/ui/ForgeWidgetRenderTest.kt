package com.ironlog.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.widget.BodyWeightWidgetContent
import com.ironlog.app.widget.TrainingSummaryWidgetContent
import com.ironlog.app.widget.WidgetAppearance
import com.ironlog.app.widget.WidgetActivitySummary
import com.ironlog.app.widget.WidgetWeightPoint
import com.ironlog.app.widget.ForgeFoxWidgetContent
import com.ironlog.app.widget.ForgeWidgetLayoutClass
import com.ironlog.app.widget.WidgetState
import com.ironlog.app.widget.WidgetVisualState
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(AndroidJUnit4::class)
class ForgeWidgetRenderTest {
    @Test
    fun renderGlanceLayoutsAtLauncherSizes() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fontScale = context.resources.configuration.fontScale
        val state = WidgetState(
            grade = "Steel",
            level = 12,
            xpInLevel = 75,
            xpForNextLevel = 125,
            weeklyGoal = 4,
            weekSessionsCount = 3,
            dailyStreakDays = 8,
            weeklyCompletion = listOf(true, false, true, false, true, false, false),
            recommendedDayName = "Upper body",
            primaryActionLabel = "Open workout plan",
            primaryActionRoute = "Home",
            visualState = WidgetVisualState.ACTIVE_STREAK,
            latestWeight = WidgetWeightPoint(1_795_564_800_000L, 82.4),
            recentWeights = listOf(
                WidgetWeightPoint(1_794_355_200_000L, 83.2),
                WidgetWeightPoint(1_794_960_000_000L, 82.8),
                WidgetWeightPoint(1_795_564_800_000L, 82.4),
            ),
            activitySummary = WidgetActivitySummary(3, 14_520.0, 5800.0, 21000.0, 4, 186),
        )
        val output = if (context.packageName.endsWith(".searchqa")) {
            context.getExternalFilesDir("widget-previews")
        } else null
        val cases = listOf(
            RenderCase("iron-ledger", DpSize(110.dp, 110.dp), ForgeWidgetLayoutClass.SMALL, state, "Steel"),
            RenderCase("next-workout-compact", DpSize(250.dp, 110.dp), ForgeWidgetLayoutClass.WIDE, state, "Upper body"),
            RenderCase("next-workout-wide", DpSize(320.dp, 160.dp), ForgeWidgetLayoutClass.WIDE, state, "Upper body"),
            RenderCase("training-week-square", DpSize(220.dp, 220.dp), ForgeWidgetLayoutClass.TALL, state, "3 / 4 days"),
            RenderCase("training-week-tall", DpSize(220.dp, 320.dp), ForgeWidgetLayoutClass.TALL, state, "3 / 4 days"),
            RenderCase(
                "training-week-legacy", DpSize(220.dp, 220.dp), ForgeWidgetLayoutClass.TALL,
                state.copy(weeklyCompletion = emptyList()), "Completion dates unavailable",
            ),
            RenderCase("next-workout-training-poses", DpSize(320.dp, 160.dp), ForgeWidgetLayoutClass.WIDE,
                state, "Upper body", appearance = WidgetAppearance.TRAINING),
            RenderCase("next-workout-text-only", DpSize(320.dp, 160.dp), ForgeWidgetLayoutClass.WIDE,
                state, "Upper body", appearance = WidgetAppearance.DATA_ONLY),
            RenderCase("body-weight-data", DpSize(320.dp, 160.dp), ForgeWidgetLayoutClass.WIDE,
                state, "82.4 kg", appearance = WidgetAppearance.DATA_ONLY, metric = Metric.WEIGHT),
            RenderCase("activity-summary", DpSize(220.dp, 220.dp), ForgeWidgetLayoutClass.TALL,
                state, "186", appearance = WidgetAppearance.TRAINING, metric = Metric.ACTIVITY),
            RenderCase("body-weight-empty", DpSize(220.dp, 220.dp), ForgeWidgetLayoutClass.TALL,
                state.copy(latestWeight = null, recentWeights = emptyList()), "Log a weight", metric = Metric.WEIGHT),
        )
        for (case in cases) {
            val views = GlanceRemoteViews().compose(context = context, size = case.size) {
                when (case.metric) {
                    Metric.WEIGHT -> BodyWeightWidgetContent(case.state, case.appearance)
                    Metric.ACTIVITY -> TrainingSummaryWidgetContent(case.state, case.appearance)
                    null -> ForgeFoxWidgetContent(case.state, case.purpose, fontScale, case.appearance)
                }
            }.remoteViews
            val density = context.resources.displayMetrics.density
            val width = (case.size.width.value * density).toInt()
            val height = (case.size.height.value * density).toInt()
            instrumentation.runOnMainSync {
                val host = FrameLayout(context)
                val content = views.apply(context, host)
                host.addView(content, FrameLayout.LayoutParams(width, height))
                host.measure(exactly(width), exactly(height))
                host.layout(0, 0, width, height)
                val label = textViews(host).firstOrNull { it.text.toString() == case.expected }
                assertTrue("${case.name} must display ${case.expected}", label != null && label.height > 0)
                if (output != null) {
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    host.draw(Canvas(bitmap))
                    File(output, "${case.name}.png").outputStream().use {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    bitmap.recycle()
                }
            }
        }
    }

    private fun exactly(px: Int): Int = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)

    private fun textViews(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { textViews(view.getChildAt(it)) }
        else -> emptyList()
    }

    private enum class Metric { WEIGHT, ACTIVITY }

    private data class RenderCase(
        val name: String,
        val size: DpSize,
        val purpose: ForgeWidgetLayoutClass,
        val state: WidgetState,
        val expected: String,
        val appearance: WidgetAppearance = WidgetAppearance.CLASSIC,
        val metric: Metric? = null,
    )
}
