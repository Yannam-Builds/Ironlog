package com.ironlog.app.ui

import com.ironlog.app.services.RestLengthTracker
import com.ironlog.app.services.WorkoutClockSnapshot
import com.ironlog.app.services.activeWorkoutLive
import com.ironlog.app.services.compactClock
import com.ironlog.app.services.elapsedClock
import com.ironlog.app.services.island.WorkoutIslandSettings
import com.ironlog.app.services.island.islandTopOffsetDp
import com.ironlog.app.services.island.restTakeoverAllowed
import com.ironlog.app.services.island.workoutIslandShouldShow
import com.ironlog.app.ui.components.TiltFilter
import com.ironlog.app.ui.screens.workout.WorkoutSetProgress
import com.ironlog.app.ui.screens.workout.restDrainFraction
import com.ironlog.app.ui.screens.workout.restFinalCueDue
import com.ironlog.app.ui.screens.workout.workoutSetProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutMotionIslandTest {
    // ---- set progress (perimeter + island)
    @Test fun `progress counts planned working sets and caps extra sets per exercise`() {
        val p = workoutSetProgress(
            plannedByIndex = mapOf(0 to 3, 1 to 4, 2 to 0),          // index 2 = warm-up row, no target
            loggedWorkingByIndex = mapOf(0 to 5, 1 to 2, 2 to 3),    // 5 > 3 caps at 3; warm-up row ignored
        )
        assertEquals(WorkoutSetProgress(5, 7), p)
        assertEquals(5f / 7f, p.fraction, 1e-6f)
    }

    @Test fun `progress encodes and rejects garbage`() {
        assertEquals(WorkoutSetProgress(4, 18), WorkoutSetProgress.decode("4/18"))
        assertEquals(WorkoutSetProgress.NONE, WorkoutSetProgress.decode(null))
        assertEquals(WorkoutSetProgress.NONE, WorkoutSetProgress.decode("x/3"))
        assertEquals(WorkoutSetProgress.NONE, WorkoutSetProgress.decode("-1/3"))
        assertEquals(0f, WorkoutSetProgress(3, 0).fraction, 0f)
        assertEquals("2/9", WorkoutSetProgress(2, 9).encode())
    }

    // ---- rest drain + final cue
    @Test fun `drain fraction and the one time final cue`() {
        assertEquals(0.5f, restDrainFraction(45_000, 90_000), 1e-6f)
        assertEquals(0f, restDrainFraction(0, 90_000), 0f)
        assertEquals(0f, restDrainFraction(5_000, 0), 0f)
        assertTrue(restFinalCueDue(10_400, 9_900))
        assertFalse(restFinalCueDue(9_900, 8_900))      // already inside: no repeat
        assertFalse(restFinalCueDue(Long.MAX_VALUE, 0))  // finished: no cue
    }

    @Test fun `rest length is remembered per revision and resets on a new rest`() {
        val t = RestLengthTracker()
        assertEquals(90_000, t.totalFor("r1", 1_000, 90_000))
        assertEquals(90_000, t.totalFor("r1", 1_000, 60_000))
        assertEquals(120_000, t.totalFor("r2", 2_000, 120_000)) // +30s / new rest: new revision
    }

    @Test fun `clock text`() {
        assertEquals("1:05", compactClock(64_100))
        assertEquals("0:01", compactClock(1))
        assertEquals("1:00:00", compactClock(3_600_000))
        assertEquals("12:04", elapsedClock(724_900))
    }

    // ---- live state parsing shared by card and island
    @Test fun `live state parses rest and progress keys`() {
        val live = activeWorkoutLive(mapOf(
            "active_workout_id" to "w1",
            "active_workout_day_name" to "Push",
            "active_workout_start_ms" to "1000",
            "active_workout_set_label" to "Set 3",
            "active_workout_set_progress" to "5/18",
            "active_workout_rest_end_ms" to "100000",
            "active_workout_rest_end_elapsed_ms" to "50000",
            "active_workout_rest_boot_count" to "7",
            "active_workout_rest_revision" to "rev",
        ))
        assertTrue(live.active)
        assertEquals(WorkoutSetProgress(5, 18), live.progress)
        val sameBoot = WorkoutClockSnapshot(wallTimeMs = 0L, elapsedRealtimeMs = 20_000, bootCount = 7)
        assertEquals(30_000, live.restRemainingMs(sameBoot))          // monotonic clock wins on the same boot
        val otherBoot = WorkoutClockSnapshot(wallTimeMs = 90_000, elapsedRealtimeMs = 1, bootCount = 8)
        assertEquals(10_000, live.restRemainingMs(otherBoot))         // wall clock after a reboot
        assertFalse(live.restPaused)
    }

    @Test fun `no session means inactive and no rest`() {
        val live = activeWorkoutLive(emptyMap())
        assertFalse(live.active)
        assertNull(live.restDeadline)
        assertEquals(0, live.restRemainingMs(WorkoutClockSnapshot(5, 5, 1)))
    }

    // ---- tilt filter
    @Test fun `tilt is relative to the starting hold, clamped and smoothed`() {
        val f = TiltFilter(rangeRad = 0.35f, smoothing = 1f, recenter = 0f)
        assertEquals(0f, f.next(pitch = 0.5f, roll = -0.2f).x, 1e-6f)    // first reading = neutral
        assertEquals(1f, f.next(pitch = 0.5f, roll = 0.5f).x, 1e-6f)     // clamped at +1
        val smooth = TiltFilter(smoothing = 0.15f, recenter = 0f)
        smooth.next(0f, 0f)
        assertTrue(smooth.next(0f, 0.35f).x in 0.1f..0.2f)              // eases toward the target
    }

    @Test fun `tilt takes the short path across the roll boundary`() {
        val filter = TiltFilter(smoothing = 1f, recenter = 0f)
        filter.next(pitch = 0f, roll = 3.13f)
        assertTrue(filter.next(pitch = 0f, roll = -3.13f).x in 0.04f..0.09f)
    }

    // ---- island permission + takeover safety
    @Test fun `island needs both the toggle and the overlay permission`() {
        assertFalse(workoutIslandShouldShow(WorkoutIslandSettings(islandEnabled = true), overlayGranted = false))
        assertFalse(workoutIslandShouldShow(WorkoutIslandSettings(islandEnabled = false), overlayGranted = true))
        assertTrue(workoutIslandShouldShow(WorkoutIslandSettings(islandEnabled = true), overlayGranted = true))
    }

    @Test fun `takeover never fires when unsafe or pointless`() {
        val on = WorkoutIslandSettings(islandEnabled = true, restTakeoverEnabled = true)
        assertTrue(restTakeoverAllowed(on, true, interactiveAndUnlocked = true, inCall = false, appInForeground = false))
        assertFalse(restTakeoverAllowed(on, true, true, inCall = true, appInForeground = false))
        assertFalse(restTakeoverAllowed(on, true, interactiveAndUnlocked = false, inCall = false, appInForeground = false))
        assertFalse(restTakeoverAllowed(on, true, true, false, appInForeground = true))
        assertFalse(restTakeoverAllowed(on.copy(restTakeoverEnabled = false), true, true, false, false))
        assertFalse(restTakeoverAllowed(on.copy(islandEnabled = false), true, true, false, false))
        assertFalse(restTakeoverAllowed(on, overlayGranted = false, true, false, false))
    }

    @Test fun `island sits just below the status bar or camera, whichever is lower`() {
        assertEquals(46f, islandTopOffsetDp(statusBarDp = 40f, cutoutBottomDp = 32f), 0f)
        assertEquals(56f, islandTopOffsetDp(statusBarDp = 40f, cutoutBottomDp = 50f), 0f)
        assertEquals(30f, islandTopOffsetDp(statusBarDp = 0f, cutoutBottomDp = 0f), 0f)
    }

    @Test fun `island icon follows the live state`() {
        fun live(vararg extra: Pair<String, String>) = activeWorkoutLive(mapOf(
            "active_workout_id" to "w", "active_workout_start_ms" to "1000", "active_workout_set_progress" to "5/18",
        ) + extra)
        val g = com.ironlog.app.services.island.IslandGlyph::class
        assertEquals("REST_DONE", com.ironlog.app.services.island.islandGlyph(live(), 0, restDone = true).name)
        assertEquals("REST_ENDING", com.ironlog.app.services.island.islandGlyph(live(), 9_000, false).name)
        assertEquals("RESTING", com.ironlog.app.services.island.islandGlyph(live(), 45_000, false).name)
        assertEquals("REST_PAUSED", com.ironlog.app.services.island.islandGlyph(live("active_workout_rest_paused_remaining_ms" to "30000"), 0, false).name)
        assertEquals("ALL_SETS_DONE", com.ironlog.app.services.island.islandGlyph(live("active_workout_set_progress" to "18/18"), 0, false).name)
        assertEquals("NOT_STARTED", com.ironlog.app.services.island.islandGlyph(live("active_workout_start_ms" to "0", "active_workout_set_progress" to "0/18"), 0, false).name)
        assertEquals("LIFTING", com.ironlog.app.services.island.islandGlyph(live(), 0, false).name)
        assertTrue(g.java.enumConstants!!.size == 7)
    }
    // ---- expanded island card text + width
    @Test fun `island face reads rest, paused and training states`() {
        val base = mapOf(
            "active_workout_id" to "w1", "active_workout_day_name" to "Push",
            "active_workout_start_ms" to "0", "active_workout_set_label" to "Set 3",
            "active_workout_set_progress" to "5/18",
        )
        val now = WorkoutClockSnapshot(wallTimeMs = 600_000, elapsedRealtimeMs = 1_000, bootCount = 2)
        val resting = com.ironlog.app.services.island.islandFace(activeWorkoutLive(base + mapOf(
            "active_workout_rest_end_ms" to "690000", "active_workout_rest_revision" to "r",
        )), now, RestLengthTracker())
        assertTrue(resting.resting)
        assertEquals("1:30", resting.timeText)
        assertEquals("Rest · Set 3 done · 5 of 18 sets", resting.statusText)
        assertEquals(1f, resting.barFraction, 1e-6f)

        val training = com.ironlog.app.services.island.islandFace(activeWorkoutLive(base + ("active_workout_start_ms" to "1")), now, RestLengthTracker())
        assertFalse(training.resting)
        assertEquals("Set 3 · 5 of 18 sets", training.statusText)
        assertEquals("Push", training.title)

        val paused = com.ironlog.app.services.island.islandFace(activeWorkoutLive(base + ("active_workout_rest_paused_remaining_ms" to "45000")), now, RestLengthTracker())
        assertEquals("Rest paused", paused.statusText)
        assertEquals("0:45", paused.timeText)
    }

    @Test fun `expanded island width is most of the screen but stays a card`() {
        assertEquals(0.9f * 400f, com.ironlog.app.services.island.islandExpandedWidthDp(400f), 1e-3f)
        assertEquals(280f, com.ironlog.app.services.island.islandExpandedWidthDp(250f), 0f)
        assertEquals(460f, com.ironlog.app.services.island.islandExpandedWidthDp(900f), 0f)
        val done = com.ironlog.app.services.island.islandFace(activeWorkoutLive(mapOf(
            "active_workout_id" to "w", "active_workout_set_label" to "Set 3", "active_workout_set_progress" to "5/18",
        )), WorkoutClockSnapshot(1, 1, 1), RestLengthTracker(), restDone = true)
        assertEquals("Rest over", done.title)
        assertEquals("Set 3 done · 5 of 18 sets", done.statusText)
    }
}