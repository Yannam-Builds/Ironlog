package com.ironlog.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.ironlog.app.R
import com.ironlog.app.services.NotificationEntryActivity
import com.ironlog.app.ui.components.ironGradeDrawable

internal enum class ForgeWidgetLayoutClass { SMALL, MEDIUM, TALL, WIDE }

internal val forgeWidgetSizes = setOf(
    DpSize(110.dp, 110.dp),
    DpSize(180.dp, 110.dp),
    DpSize(180.dp, 180.dp),
    DpSize(220.dp, 220.dp),
    DpSize(250.dp, 110.dp),
    DpSize(320.dp, 160.dp),
    DpSize(220.dp, 320.dp),
)

internal val WidgetInk = ColorProvider(Color(0xFFF5F4F8))
internal val WidgetSecondary = ColorProvider(Color(0xFFB9B9C2))
internal val WidgetTrack = ColorProvider(Color(0xFF41434F))

@Composable
internal fun ForgeFoxWidgetContent(
    state: WidgetState,
    preferredLayout: ForgeWidgetLayoutClass,
    fontScale: Float,
    appearance: WidgetAppearance = WidgetAppearance.CLASSIC,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val layout = resolveForgeWidgetLayoutClass(size.width.value, size.height.value, preferredLayout)
    val content = forgeWidgetPurposeContent(state, preferredLayout)
    val accent = ColorProvider(forgeWidgetAccent(state))
    val compact = layout == ForgeWidgetLayoutClass.SMALL
    val isLedger = preferredLayout == ForgeWidgetLayoutClass.SMALL
    val roomyText = fontScale < 1.3f
    val artwork = ForgeFoxWidgetAssets.artworkFor(state.visualState, appearance)
    val inlineArt = artwork != null && layout == ForgeWidgetLayoutClass.WIDE && size.width >= 300.dp &&
        size.height >= 144.dp && roomyText
    val belowArt = artwork != null && layout == ForgeWidgetLayoutClass.TALL && size.height >= 300.dp && roomyText

    val modifier = widgetSurface(context, content.route, compact || size.height <= 120.dp)

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            if (isLedger) {
                Image(
                    provider = ImageProvider(ironGradeDrawable(state.grade)),
                    contentDescription = null,
                    modifier = GlanceModifier.size(if (compact) 24.dp else 36.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                WidgetLabel(content.label)
            }
            Spacer(GlanceModifier.height(4.dp))
            Text(
                text = content.headline,
                maxLines = if (compact && (isLedger || !roomyText)) 1 else 2,
                style = TextStyle(
                    color = WidgetInk,
                    fontSize = when {
                        compact && isLedger && content.headline.length > 9 -> 13.sp
                        compact -> 19.sp
                        content.showWeeklyCompletion -> 29.sp
                        else -> 25.sp
                    },
                    fontWeight = FontWeight.Bold,
                ),
            )
            if (roomyText || size.height >= 150.dp) {
                Spacer(GlanceModifier.height(4.dp))
                val action = preferredLayout == ForgeWidgetLayoutClass.WIDE || preferredLayout == ForgeWidgetLayoutClass.MEDIUM
                Text(
                    text = if (action) "${content.detail} ›" else content.detail,
                    maxLines = 1,
                    style = TextStyle(color = if (action) accent else WidgetSecondary, fontSize = 12.sp),
                )
            }
            if (roomyText || size.height >= 175.dp) {
                when {
                    content.showWeeklyCompletion && size.width >= 176.dp -> TrainingWeek(state, accent)
                    isLedger -> LedgerProgress(state, accent)
                }
            }
            if (belowArt) {
                Spacer(GlanceModifier.height(12.dp))
                Mascot(requireNotNull(artwork), GlanceModifier.fillMaxWidth().height(110.dp))
            }
        }
        if (inlineArt) {
            Spacer(GlanceModifier.width(12.dp))
            Box(
                GlanceModifier.size(100.dp).background(ImageProvider(R.drawable.widget_inset), ContentScale.FillBounds)
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Mascot(requireNotNull(artwork), GlanceModifier.fillMaxSize())
            }
        }
    }
}

@Composable
internal fun TrainingWeek(state: WidgetState, accent: ColorProvider, topGap: androidx.compose.ui.unit.Dp = 12.dp) {
    val days = forgeWidgetWeek(state)
    Spacer(GlanceModifier.height(topGap))
    if (days == null) {
        Text(weeklyCompletionText(state), maxLines = 1, style = TextStyle(color = WidgetSecondary, fontSize = 11.sp))
        return
    }
    Row(
        GlanceModifier.fillMaxWidth()
            .background(ImageProvider(R.drawable.widget_inset), ContentScale.FillBounds)
            .semantics { contentDescription = weeklyCompletionText(state) }
            .padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        days.forEach { day ->
            Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    GlanceModifier.size(12.dp, 4.dp)
                        .cornerRadius(1.dp)
                        .background(if (day.completed) accent else WidgetTrack),
                ) {}
                Spacer(GlanceModifier.height(4.dp))
                Text(day.name.take(2), maxLines = 1, style = TextStyle(
                    color = if (day.completed) WidgetInk else WidgetSecondary,
                    fontWeight = if (day.completed) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 10.sp,
                ))
            }
        }
    }
}

@Composable
private fun LedgerProgress(state: WidgetState, accent: ColorProvider) {
    val percentage = (state.xpPercent * 100).toInt()
    Spacer(GlanceModifier.height(8.dp))
    if (LocalSize.current.height >= 155.dp) {
        Text("$percentage% to next level", maxLines = 1, style = TextStyle(color = WidgetSecondary, fontSize = 11.sp))
        Spacer(GlanceModifier.height(4.dp))
    }
    LinearProgressIndicator(
        progress = state.xpPercent,
        modifier = GlanceModifier.fillMaxWidth().height(4.dp)
            .semantics { contentDescription = "$percentage percent to next level" },
        color = accent,
        backgroundColor = WidgetTrack,
    )
}

@Composable
internal fun Mascot(drawable: Int, modifier: GlanceModifier) {
    Image(
        provider = ImageProvider(drawable),
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}

internal fun widgetSurface(context: Context, route: String, compact: Boolean): GlanceModifier =
    GlanceModifier.fillMaxSize()
        .background(ImageProvider(R.drawable.widget_graphite), ContentScale.FillBounds)
        .cornerRadius(if (compact) 18.dp else 24.dp)
        .clickable(
            actionStartActivity(
                Intent(context, NotificationEntryActivity::class.java)
                    .putExtra(NotificationEntryActivity.EXTRA_ROUTE, route),
            ),
        )
        .padding(if (compact) 12.dp else 16.dp)


@Composable
internal fun WidgetLabel(label: String, modifier: GlanceModifier = GlanceModifier) {
    Text(
        label,
        modifier = modifier,
        maxLines = 1,
        style = TextStyle(color = WidgetSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium),
    )
}
