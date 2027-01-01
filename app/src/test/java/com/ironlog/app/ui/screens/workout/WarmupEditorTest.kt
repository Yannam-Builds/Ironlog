package com.ironlog.app.ui.screens.workout

import com.ironlog.app.domain.training.WarmupPreset
import com.ironlog.app.domain.training.WarmupRounding
import com.ironlog.app.domain.training.WarmupStep
import org.junit.Assert.*
import org.junit.Test

class WarmupEditorTest {
    @Test fun `visual draft preserves percent precision and converts displayed increment once`() {
        val steps = listOf(WarmupStep(42.5, 8), WarmupStep(75.0, 3))
        val preset = warmupPresetFromDraft(steps, WarmupRounding.NEAREST, "5,5", "lbs")
        assertEquals(steps, preset.steps)
        assertEquals(WarmupRounding.NEAREST, preset.rounding)
        assertEquals(2.495, preset.incrementKg, 0.00001)
    }

    @Test fun `step adjustments cannot cross neighbors or leave valid reps`() {
        val steps = listOf(WarmupStep(40.0, 8), WarmupStep(45.0, 1))
        assertNull(adjustWarmupStep(steps, 0, percentDelta = 5.0))
        assertNull(adjustWarmupStep(steps, 1, repsDelta = -1))
        assertEquals(WarmupStep(35.0, 8), adjustWarmupStep(steps, 0, percentDelta = -5.0)?.first())
        assertEquals(WarmupStep(45.0, 2), adjustWarmupStep(steps, 1, repsDelta = 1)?.last())
    }

    @Test fun `adding steps respects the twelve step bound and increasing percentages`() {
        var steps = WarmupPreset().steps
        while (steps.size < 12) steps = appendWarmupStep(steps)!!
        assertEquals(12, steps.size)
        assertTrue(steps.zipWithNext().all { (a, b) -> a.percent < b.percent })
        assertTrue(steps.last().percent < 100)
        assertNull(appendWarmupStep(steps))
    }

    @Test fun `invalid draft cannot be saved`() {
        val invalid = listOf(emptyList(), listOf(WarmupStep(0.0, 8)), listOf(WarmupStep(100.0, 8)),
            listOf(WarmupStep(Double.NaN, 8)), listOf(WarmupStep(40.0, 0)), listOf(WarmupStep(40.0, 101)),
            List(13) { WarmupStep((it + 1) * 5.0, 8) }, listOf(WarmupStep(50.0, 8), WarmupStep(40.0, 5)))
        for (steps in invalid) assertTrue(runCatching { warmupPresetFromDraft(steps, WarmupRounding.DOWN, "2.5", "kg") }.isFailure)
        for (increment in listOf("", "0", "NaN", "Infinity", "-1", "101"))
            assertTrue(runCatching { warmupPresetFromDraft(WarmupPreset().steps, WarmupRounding.DOWN, increment, "kg") }.isFailure)
    }
}
