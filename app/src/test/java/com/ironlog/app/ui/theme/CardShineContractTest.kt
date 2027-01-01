package com.ironlog.app.ui.theme

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class CardShineContractTest {
    @Test fun `workout card restores a controllable animated shine`() {
        val source = File("src/main/java/com/ironlog/app/ui/screens/home/HomeScreen.kt").readText()
        // Idle sweeps at rest. Active follows tilt, with a timed fallback on devices without a sensor.
        assertTrue("Workout card must draw its shine", source.contains(".workoutCardShine(c.accent, tilt, motionAllowed, idle = !isWorkoutActive)"))
        val motion = File("src/main/java/com/ironlog/app/ui/components/WorkoutCardMotion.kt").readText()
        assertTrue("Shine must honour the saved switch", motion.contains("if (!LocalCardShineEnabled.current) return this"))
        assertTrue("Sweep only on idle or without a tilt sensor", motion.contains("if (moving && (idle || !tilt.available))"))
    }

    @Test fun `appearance and root share the saved shine setting`() {
        val settings = File("src/main/java/com/ironlog/app/ui/screens/settings/SettingsScreen.kt").readText()
        val root = File("src/main/java/com/ironlog/app/ui/IronLogApp.kt").readText()
        assertTrue("Appearance needs a shine switch", settings.contains("CardShineSettingsCard()"))
        assertTrue("Root needs the saved preference", root.contains("LocalCardShineEnabled provides cardShineEnabled"))
    }
}
