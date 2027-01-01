package com.ironlog.app.ui.screens.workout

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveWorkoutElapsedPresentationTest {
    private val source = File(requireNotNull(System.getProperty("user.dir"))).resolve(
        "src/main/java/com/ironlog/app/ui/screens/workout/ActiveWorkoutTopBarAndHud.kt",
    ).readText()

    @Test
    fun `elapsed header renders zero consistently before the first set`() {
        assertTrue(source.contains("value = formatDurationShort(elapsedSeconds)"))
        assertFalse(source.contains("else \"--:--\""))
        assertTrue(source.contains("vm.elapsedSeconds.collectAsStateWithLifecycle()"))
        val screen = File(requireNotNull(System.getProperty("user.dir"))).resolve(
            "src/main/java/com/ironlog/app/ui/screens/workout/ActiveWorkoutScreen.kt",
        ).readText()
        assertTrue("The actual screen must render the elapsed HUD", screen.contains("ActiveWorkoutRollingTimerText(vm, c)"))
    }
}
