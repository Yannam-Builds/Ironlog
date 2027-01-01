package com.ironlog.app.data.health

import androidx.health.connect.client.records.SleepSessionRecord as Sleep
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class StagedSleepTest {
    private val start = Instant.parse("2026-10-26T22:00:00Z")
    private fun at(hours: Long) = start.plusSeconds(hours * 3600)
    private fun stage(from: Long, to: Long, type: Int) = SleepStageInterval(at(from), at(to), type)

    @Test fun `awake intervals are clipped merged and subtracted once across overlaps`() {
        val stages = listOf(stage(-2, 10, Sleep.STAGE_TYPE_SLEEPING),
            stage(-1, 1, Sleep.STAGE_TYPE_AWAKE), stage(0, 2, Sleep.STAGE_TYPE_AWAKE_IN_BED),
            stage(7, 10, Sleep.STAGE_TYPE_OUT_OF_BED))
        assertEquals(5.0, stagedSleepHours(start, at(8), stages)!!, 0.00001)
    }

    @Test fun `overlapping asleep stages never double count`() {
        assertEquals(8.0, stagedSleepHours(start, at(8), listOf(
            stage(0, 6, Sleep.STAGE_TYPE_LIGHT), stage(4, 8, Sleep.STAGE_TYPE_DEEP),
            stage(6, 8, Sleep.STAGE_TYPE_REM)))!!, 0.00001)
    }

    @Test fun `missing unknown and uncovered stages do not invent sleep`() {
        assertNull(stagedSleepHours(start, at(8), emptyList()))
        assertNull(stagedSleepHours(start, at(8), listOf(stage(0, 8, Sleep.STAGE_TYPE_UNKNOWN))))
        assertNull(stagedSleepHours(start, at(8), listOf(stage(0, 7, Sleep.STAGE_TYPE_SLEEPING))))
        assertNull(stagedSleepHours(at(8), start, emptyList()))
    }

    @Test fun `fully awake session is zero while external stages are ignored`() {
        assertEquals(0.0, stagedSleepHours(start, at(8), listOf(stage(0, 8, Sleep.STAGE_TYPE_AWAKE),
            stage(10, 12, Sleep.STAGE_TYPE_SLEEPING)))!!, 0.00001)
    }
}
