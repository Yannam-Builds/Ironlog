package com.ironlog.app.ui.screens.workout

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutSummaryModeContractTest {
    @Test fun `completion receives the selected intelligence mode`() {
        val source = File("src/main/java/com/ironlog/app/ui/screens/workout/ActiveWorkoutScreen.kt").readText()
        val modals = File("src/main/java/com/ironlog/app/ui/screens/workout/ActiveWorkoutModals.kt").readText()
        assertTrue("Summary must receive mode, not just saved credentials", source.contains("intelligenceMode = appSettings.intelligenceMode"))
        assertTrue("The actual screen must invoke the extracted completion sheet", source.contains("WorkoutCompletionSheet("))
        assertTrue("Summary must use the mode-scoped debrief", modals.contains("WorkoutCloudDebrief("))
        assertTrue("The extracted summary must forward the selected mode", modals.contains("intelligenceMode = intelligenceMode"))
    }
    @Test fun `workout observes credential-only changes`() {
        val source = File("src/main/java/com/ironlog/app/ui/screens/workout/ActiveWorkoutScreen.kt").readText()
        assertTrue(source.contains("CloudAiKeyStore.revision.collectAsStateWithLifecycle()"))
    }
}
