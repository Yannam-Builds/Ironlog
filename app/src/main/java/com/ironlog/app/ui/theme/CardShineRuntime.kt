package com.ironlog.app.ui.theme

import com.ironlog.app.util.commitChecked
import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.IOException

val LocalCardShineEnabled = staticCompositionLocalOf { true }

internal class SharedPreferencesCardShineStorage(private val preferences: SharedPreferences) : CardShineStorage {
    override fun read(): Any? = preferences.all[AppearancePreferenceKeys.CARD_SHINE]
    override fun write(enabled: Boolean) {
        val before = read()
        if (!preferences.commitChecked { putBoolean(AppearancePreferenceKeys.CARD_SHINE, enabled) }) {
            // A failed commit may already have changed SharedPreferences' in-memory value.
            preferences.edit {
                if (before is Boolean) putBoolean(AppearancePreferenceKeys.CARD_SHINE, before) else remove(AppearancePreferenceKeys.CARD_SHINE)
            }
            throw IOException("Card shine could not be saved. Please try again.")
        }
    }

}

object CardShineRuntime {
    @Volatile private var instance: CardShineStore? = null
    fun store(context: Context): CardShineStore = instance ?: synchronized(this) {
        instance ?: CardShineStore(SharedPreferencesCardShineStorage(
            context.applicationContext.getSharedPreferences(AppearancePreferenceKeys.FILE, Context.MODE_PRIVATE),
        )).also { instance = it }
    }
}
