package com.ironlog.app.navigation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.ironlog.app.ui.theme.IronLogThemes
import org.junit.Assert.*
import org.junit.Test

class Phase8AppearanceTest {
    @Test fun `only explicit battery disables expensive navigation rendering`() {
        assertFalse(navigationGraphicsEnabled("battery"))
        for (raw in listOf(null, "balanced", "auto", "max", "future-mode", "")) {
            assertTrue("$raw retains balanced behavior", navigationGraphicsEnabled(raw))
        }
    }

    @Test fun `floating workout resumes outside settled Home only`() {
        for (tab in 0..4) {
            assertFalse(showFloatingWorkoutPill(false, tab))
            assertEquals(tab != 0, showFloatingWorkoutPill(true, tab))
        }
    }

    @Test fun `solid light selection is visible and keeps readable endpoints`() {
        val colors = IronLogThemes.Light
        val tints = solidTabPillTints(colors)
        assertEquals(.14f, tints.first.alpha, .002f)
        assertEquals(.08f, tints.second.alpha, .002f)
        for (tint in listOf(tints.first, tints.second)) {
            val background = tint.compositeOver(colors.tabBg).luminance()
            assertTrue(background < colors.tabBg.luminance())
            for (step in 0..10) {
                val ink = liquidGlassTabInk(colors, step / 10f)
                val contrast = (background + .05f) / (ink.luminance() + .05f)
                assertTrue("Solid Light selection needs readable ink: $contrast", contrast >= 4.5f)
            }
        }
        assertEquals(Color.White.copy(alpha = .30f) to Color.White.copy(alpha = .10f),
            solidTabPillTints(IronLogThemes.Dark))
    }

    @Test fun `subtle surfaces sit between background and raised cards in eight palettes`() {
        for (colors in listOf(IronLogThemes.BurntTerracotta, IronLogThemes.CrimsonSteel,
            IronLogThemes.DeepForest, IronLogThemes.ElectricLemon, IronLogThemes.MidnightTeal,
            IronLogThemes.ObsidianSilver, IronLogThemes.RoyalAmethyst, IronLogThemes.TitaniumBlue)) {
            assertTrue(colors.name, colors.surface.luminance() > colors.bg.luminance())
            assertTrue(colors.name, colors.surface.luminance() < colors.card.luminance())
        }
    }
}
