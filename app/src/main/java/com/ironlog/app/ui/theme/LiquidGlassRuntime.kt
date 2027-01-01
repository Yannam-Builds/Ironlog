package com.ironlog.app.ui.theme

import com.ironlog.app.util.commitChecked
import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.IOException

val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

internal class SharedPreferencesLiquidGlassStorage(private val preferences: SharedPreferences) : LiquidGlassStorage {
    override fun read(): Any? = preferences.all[AppearancePreferenceKeys.LIQUID_GLASS]

    override fun write(enabled: Boolean) {
        val before = read()
        if (!preferences.commitChecked { putBoolean(AppearancePreferenceKeys.LIQUID_GLASS, enabled) }) {
            // Failed commits may have updated SharedPreferences' in-memory cache already.
            preferences.edit {
                if (before is Boolean) putBoolean(AppearancePreferenceKeys.LIQUID_GLASS, before) else remove(AppearancePreferenceKeys.LIQUID_GLASS)
            }
            throw IOException("Liquid glass navigation could not be saved. Please try again.")
        }
    }

}

object LiquidGlassRuntime {
    @Volatile private var instance: LiquidGlassStore? = null

    fun store(context: Context): LiquidGlassStore = instance ?: synchronized(this) {
        instance ?: LiquidGlassStore(SharedPreferencesLiquidGlassStorage(
            context.applicationContext.getSharedPreferences(AppearancePreferenceKeys.FILE, Context.MODE_PRIVATE),
        )).also { instance = it }
    }
}
