package com.ironlog.app.ui.screens.settings

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsConsoleSourceContractTest {
    private val source = File(
        "src/main/java/com/ironlog/app/ui/screens/settings/SettingsScreen.kt",
    ).readText().replace("\r\n", "\n")

    @Test
    fun `settings uses the console and focused detail surface contract`() {
        assertTrue(source.contains("SettingsConsoleLanding("))
        assertTrue(source.contains("SettingsDetailHeader("))
        assertTrue(source.contains("SettingsDangerZone("))
    }

    @Test
    fun `rendering control persists explicit choices and gates capture plus rendering`() {
        assertTrue(source.contains("\"battery\" to \"Battery\", \"balanced\" to \"Balanced\""))
        // CLAUDE-PHONE-013: selection reflects the effective mode; the click still persists the explicit choice.
        assertTrue(source.contains("val effectiveMode = renderingEffectiveMode(settings.performanceMode)"))
        assertTrue(source.contains("val selected = effectiveMode == mode"))
        assertTrue(source.contains("vm.mutateSettingsAsync { it.copy(performanceMode = mode) }"))
        assertTrue(source.contains("Role.RadioButton"))
        val navigation = File("src/main/java/com/ironlog/app/navigation/AppNavigator.kt").readText().replace("\r\n", "\n")
        assertTrue(navigation.contains("tabSettings.containsKey(\"ironlog_settings\") && navigationGraphicsEnabled(performanceMode)"))
        assertTrue(navigation.contains("LocalLiquidGlassEnabled.current && graphicsEnabled"))
        assertTrue(navigation.contains("if (liquidGlassEnabled) Modifier.hazeSource(hazeState) else Modifier"))
        assertTrue(navigation.contains("graphicsEnabled = graphicsEnabled"))
        val bar = File("src/main/java/com/ironlog/app/navigation/IronLogTabBar.kt").readText().replace("\r\n", "\n")
        assertTrue(bar.contains("LocalLiquidGlassEnabled.current && graphicsEnabled"))
        assertTrue(bar.contains("if (glassEnabled) {\n            LiquidGlassBackground("))
    }
}
