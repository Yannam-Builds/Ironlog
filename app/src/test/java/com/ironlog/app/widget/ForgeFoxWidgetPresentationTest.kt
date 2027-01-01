package com.ironlog.app.widget

import com.ironlog.app.R
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class ForgeFoxWidgetPresentationTest {
    @Test
    fun `layout resolver classifies canonical widget sizes`() {
        assertEquals(
            ForgeWidgetLayoutClass.SMALL,
            resolveForgeWidgetLayoutClass(110f, 110f, ForgeWidgetLayoutClass.MEDIUM),
        )
        assertEquals(
            ForgeWidgetLayoutClass.MEDIUM,
            resolveForgeWidgetLayoutClass(180f, 180f, ForgeWidgetLayoutClass.SMALL),
        )
        assertEquals(
            ForgeWidgetLayoutClass.TALL,
            resolveForgeWidgetLayoutClass(220f, 320f, ForgeWidgetLayoutClass.MEDIUM),
        )
        assertEquals(
            ForgeWidgetLayoutClass.WIDE,
            resolveForgeWidgetLayoutClass(320f, 160f, ForgeWidgetLayoutClass.MEDIUM),
        )
    }

    @Test
    fun `streak icon uses the single official drawable resource`() {
        assertEquals(R.drawable.ic_forge_streak_dumbbell, ForgeFoxWidgetAssets.streakIcon)
    }

    @Test
    fun `training week preserves exact completed days and refuses incomplete history`() {
        val days = listOf(false, true, false, false, true, false, true)
        val state = WidgetState(weeklyCompletion = days)
        assertEquals(listOf("Tue", "Fri", "Sun"), forgeWidgetWeek(state)?.filter { it.completed }?.map { it.name })
        assertEquals(null, forgeWidgetWeek(state.copy(weekSessionsCount = 3, weeklyCompletion = days.dropLast(1))))
    }

    @Test
    fun `dashboard minimum width and height have a wide render target`() {
        assertEquals(ForgeWidgetLayoutClass.WIDE, resolveForgeWidgetLayoutClass(250f, 110f, ForgeWidgetLayoutClass.WIDE))
        org.junit.Assert.assertTrue(forgeWidgetSizes.any { it.width.value == 250f && it.height.value == 110f })
    }
    @Test
    fun `all training poses differ from classic art and data mode hides them`() {
        for (state in WidgetVisualState.entries) {
            org.junit.Assert.assertNotEquals(ForgeFoxWidgetAssets.artworkFor(state, WidgetAppearance.CLASSIC),
                ForgeFoxWidgetAssets.artworkFor(state, WidgetAppearance.TRAINING))
            assertEquals(null, ForgeFoxWidgetAssets.artworkFor(state, WidgetAppearance.DATA_ONLY))
        }
    }

    @Test
    fun `weight trend sorts by time and ignores invalid and duplicate records`() {
        val a = WidgetWeightPoint(10L, 81.0)
        val b = WidgetWeightPoint(20L, 80.0)
        assertEquals(listOf(a, b), weightSparklineWeights(listOf(b, a, a, WidgetWeightPoint(5L, Double.NaN))))
    }
    @Test
    fun `every launcher widget declares its own preview assets`() {
        val resources = File(requireNotNull(System.getProperty("user.dir")), "src/main/res")
        val providers = resources.resolve("xml").listFiles().orEmpty()
            .filter { it.name.endsWith("_widget_info.xml") }
        val previewNames = providers.map { provider ->
            val name = "widget_preview_" + provider.name.removeSuffix("_widget_info.xml")
            val settings = provider.readText()
            assertTrue(settings.contains("android:previewImage=\"@drawable/$name\""))
            val modern = resources.resolve("xml-v31").resolve(provider.name).readText()
            assertTrue(modern.contains("android:previewImage=\"@drawable/$name\""))
            assertTrue(modern.contains("android:description=\"@string/"))
            assertEquals(settings.lines(), modern.lines().filterNot {
                it.trimStart().startsWith("android:previewLayout=") || it.trimStart().startsWith("android:description=")
            })
            assertTrue(modern.contains("android:previewLayout=\"@layout/$name\""))
            assertTrue(resources.resolve("layout/$name.xml").readText().contains("@drawable/$name"))
            assertTrue(resources.resolve("drawable-nodpi/$name.png").length() > 0L)
            name
        }
        assertEquals(5, previewNames.toSet().size)
    }

}
