package com.ironlog.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSelectionTest {
    @Test fun newInstallsUsePeriwinkleOnGrey() {
        assertEquals(ThemeSelection("periwinkle", ThemeSurface.GREY), ThemeSelection.fromStored(null))
        assertEquals(IronLogThemes.Dark.bg, IronLogThemes.byName(null).bg)
        assertEquals(Color(0xFF9A9DFF), IronLogThemes.byName(null).accent)
        assertEquals(IronLogThemes.Dark, IronLogThemes.byName("dark"))
    }

    @Test fun legacyPresetsKeepTheirOriginalAppearance() {
        assertEquals(IronLogThemes.OnyxGreen, IronLogThemes.byName("onyx_green"))
        assertEquals(IronLogThemes.Light, IronLogThemes.byName("light"))
        assertEquals(IronLogThemes.Amoled, IronLogThemes.byName("amoled"))
        assertEquals(IronLogThemes.MidnightBlue, IronLogThemes.byName("midnight_blue"))
        assertEquals(ThemeSurface.AMOLED, ThemeSelection.fromStored("amoled").effectiveSurface)
        assertEquals(ThemeSurface.LIGHT, ThemeSelection.fromStored("light").effectiveSurface)
    }

    @Test fun encodedAccentAndSurfaceRoundTripIndependently() {
        val grey = ThemeSelection.encode("raspberry", ThemeSurface.GREY)
        val amoled = ThemeSelection.encode("raspberry", ThemeSurface.AMOLED)
        assertEquals(ThemeSelection("raspberry", ThemeSurface.AMOLED), ThemeSelection.fromStored(amoled))
        assertEquals(IronLogThemes.Dark.bg, IronLogThemes.byName(grey).bg)
        assertEquals(Color.Black, IronLogThemes.byName(amoled).bg)
        assertEquals(IronLogThemes.byName(grey).accent, IronLogThemes.byName(amoled).accent)
    }

    @Test fun everyAccentHasReadableButtonTextAndLabelContrast() {
        for (accent in themeAccents) {
            for (surface in ThemeSurface.entries) {
                val theme = IronLogThemes.byName(ThemeSelection.encode(accent.id, surface))
                assertTrue("${accent.id} ${surface.id} button", contrast(theme.accent, theme.textOnAccent) >= 4.5)
                assertTrue("${accent.id} ${surface.id} label", contrast(theme.accent, theme.card) >= 4.5)
            }
        }
    }

    private fun contrast(first: Color, second: Color): Double {
        val a = first.luminance() + 0.05
        val b = second.luminance() + 0.05
        return maxOf(a, b) / minOf(a, b)
    }
}
