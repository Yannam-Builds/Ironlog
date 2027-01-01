package com.ironlog.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal enum class ThemeSurface(val id: String, val label: String) {
    GREY("grey", "Grey"),
    AMOLED("amoled", "AMOLED"),
    LIGHT("light", "Light"),
}

internal data class ThemeAccent(val id: String, val label: String, val color: Color? = null)

internal val themeAccents = listOf(
    ThemeAccent("shift_green", "Shift Green"),
    ThemeAccent("onyx_green", "Mint"),
    ThemeAccent("deep_forest", "Sage"),
    ThemeAccent("lime", "Lime", Color(0xFFBDEB67)),
    ThemeAccent("jade", "Jade", Color(0xFF41E4B8)),
    ThemeAccent("midnight_teal", "Teal"),
    ThemeAccent("glacier", "Glacier", Color(0xFF69D7FF)),
    ThemeAccent("midnight_blue", "Midnight Blue"),
    ThemeAccent("titanium_blue", "Titanium Blue"),
    ThemeAccent("periwinkle", "Periwinkle", Color(0xFF9A9DFF)),
    ThemeAccent("royal_amethyst", "Amethyst"),
    ThemeAccent("orchid", "Orchid", Color(0xFFF2A1FF)),
    ThemeAccent("raspberry", "Raspberry", Color(0xFFFF7EA8)),
    ThemeAccent("crimson_steel", "Rose"),
    ThemeAccent("dark", "Ember"),
    ThemeAccent("burnt_terracotta", "Terracotta"),
    ThemeAccent("honey", "Honey", Color(0xFFFFC261)),
    ThemeAccent("electric_lemon", "Lemon"),
    ThemeAccent("sand", "Sand", Color(0xFFE6CEAA)),
    ThemeAccent("obsidian_silver", "Silver"),
    ThemeAccent("monet", "Wallpaper"),
)

/** Keep legacy theme IDs working until the user picks an accent or surface. */
internal data class ThemeSelection(val accentId: String, val surface: ThemeSurface?) {
    val effectiveSurface: ThemeSurface
        get() = surface ?: if (accentId == "onyx_green") ThemeSurface.AMOLED else ThemeSurface.GREY

    val summary: String
        get() = themeAccents.firstOrNull { it.id == accentId }?.label ?: "Ember"

    companion object {
        fun fromStored(stored: String?): ThemeSelection {
            if (stored == null) return fromStored(IronLogThemes.DEFAULT_THEME)
            if (stored == "amoled") return ThemeSelection("dark", ThemeSurface.AMOLED)
            if (stored == "light") return ThemeSelection("dark", ThemeSurface.LIGHT)
            val accent = stored?.substringBefore(':')
            if (themeAccents.none { it.id == accent }) return ThemeSelection("dark", null)
            val surface = ThemeSurface.entries.firstOrNull { it.id == stored?.substringAfter(':', "") }
            return ThemeSelection(checkNotNull(accent), surface)
        }

        fun encode(accentId: String, surface: ThemeSurface): String = "$accentId:${surface.id}"
    }
}

internal fun extraAccent(id: String): IronLogThemeTokens? =
    themeAccents.firstOrNull { it.id == id }?.color?.let { accent ->
        IronLogThemes.Dark.copy(accent = accent)
    }

internal fun applyThemeSurface(palette: IronLogThemeTokens, surface: ThemeSurface): IronLogThemeTokens {
    val neutral = when (surface) {
        ThemeSurface.GREY -> IronLogThemes.Dark
        ThemeSurface.AMOLED -> IronLogThemes.Amoled
        ThemeSurface.LIGHT -> IronLogThemes.Light
    }
    val accent = if (surface == ThemeSurface.LIGHT) lerp(palette.accent, Color.Black, 0.60f) else palette.accent
    val onAccent = if (accent.luminance() >= 0.179f) Color.Black else Color.White
    return neutral.copy(
        accent = accent,
        accentSoft = accent.copy(alpha = if (surface == ThemeSurface.LIGHT) 0.12f else 0.18f),
        accentBorder = accent.copy(alpha = 0.45f),
        textOnAccent = onAccent,
        chartPrimary = accent,
    )
}
