package com.ironlog.app.widget

import androidx.core.content.edit
import android.content.Context

internal enum class WidgetAppearance(val label: String) {
    CLASSIC("Classic fox"),
    TRAINING("Training poses"),
    DATA_ONLY("Text and graphs");

    companion object {
        private const val FILE = "ironlog_widget_appearance"
        private const val KEY = "appearance"

        fun read(context: Context): WidgetAppearance {
            val saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)
            return entries.firstOrNull { it.name == saved } ?: CLASSIC
        }

        fun save(context: Context, appearance: WidgetAppearance) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit { putString(KEY, appearance.name) }
            WidgetUpdateWorker.enqueueOneTime(context)
        }
    }
}
