package com.ironlog.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class SystemBarAppearanceTest {
    @Test fun `Light uses dark system icons and dark palettes retain light icons`() {
        assertTrue(preferDarkSystemBarIcons(IronLogThemes.Light.bg))
        for (theme in listOf(IronLogThemes.Dark, IronLogThemes.Amoled,
            IronLogThemes.DeepForest, IronLogThemes.TitaniumBlue)) {
            assertFalse(theme.name, preferDarkSystemBarIcons(theme.bg))
        }
    }

    @Test fun `dynamic background chooses the higher contrast ink across gray levels`() {
        for (level in 0..255) {
            val background = Color(level, level, level)
            val luminance = background.luminance()
            val darkContrast = (luminance + .05f) / .05f
            val lightContrast = 1.05f / (luminance + .05f)
            val chosen = if (preferDarkSystemBarIcons(background)) darkContrast else lightContrast
            assertTrue("Gray $level must retain readable system icons: $chosen", chosen >= 4.5f)
            assertEquals(maxOf(darkContrast, lightContrast), chosen, .001f)
        }
    }
}
