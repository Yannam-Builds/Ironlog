package com.ironlog.app.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState

class DashboardWidget : GlanceAppWidget() {
    override val stateDefinition = WidgetStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(forgeWidgetSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val fontScale = context.resources.configuration.fontScale
        val appearance = WidgetAppearance.read(context)
        provideContent {
            ForgeFoxWidgetContent(
                state = currentState(),
                fontScale = fontScale,
                appearance = appearance,
                preferredLayout = ForgeWidgetLayoutClass.WIDE,
            )
        }
    }
}

class DashboardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DashboardWidget()
}
