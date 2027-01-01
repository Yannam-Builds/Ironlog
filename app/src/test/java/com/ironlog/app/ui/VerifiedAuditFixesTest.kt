package com.ironlog.app.ui

import com.ironlog.app.navigation.rootTabBackGoesHome
import com.ironlog.app.ui.model.HistoryEntry
import com.ironlog.app.ui.screens.home.homeAverageMinutes
import com.ironlog.app.ui.screens.home.homePlanDayAverageMinutes
import com.ironlog.app.ui.screens.home.homeRecentQualifyingSessions
import com.ironlog.app.ui.screens.settings.CLEAR_HISTORY_CONFIRM_TEXT
import com.ironlog.app.ui.screens.settings.CLEAR_HISTORY_ROW_TEXT
import com.ironlog.app.ui.screens.settings.renderingEffectiveMode
import com.ironlog.app.ui.screens.stats.historyEmptyStateCopy
import com.ironlog.app.ui.screens.stats.personalBestDateLabel
import com.ironlog.app.ui.screens.stats.personalBestRunnerUpLabel
import com.ironlog.app.ui.screens.history.validated
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/** Behavioral checks for the verified CLAUDE-PHONE audit fixes (pure presentation logic, no owner data). */
class VerifiedAuditFixesTest {
    // ---- 002 root-tab Back policy
    @Test fun `only non-home tab roots redirect back to home`() {
        assertFalse(rootTabBackGoesHome(0))
        (1..4).forEach { assertTrue(rootTabBackGoesHome(it)) }
    }

    // ---- 001 Home windows
    private val now = Instant.parse("2026-11-22T12:00:00Z")
    private fun entry(id: String, date: String, minutes: Int, day: String? = null) = HistoryEntry(
        id = id, date = date, duration = minutes * 60, planDayUid = day,
        // Eight working sets so CreditedProof eligibility does not depend on duration.
        exercises = listOf(com.ironlog.app.ui.model.HistoryExercise(id = "ex-$id", name = "Bench Press", category = "strength",
            sets = (1..8).map { com.ironlog.app.ui.model.HistoryExerciseSet(id = "$id-s$it", weight = 60.0, reps = 8.0) })),
    )

    @Test fun `stats row averages the same thirty day set it counts`() {
        val history = listOf(entry("old", "2026-08-30T00:01:00Z", 120), entry("older", "2026-08-16T09:11:00Z", 67))
        val recent = homeRecentQualifyingSessions(history, now, ZoneOffset.UTC)
        assertEquals(0, recent.size)
        assertEquals(0, homeAverageMinutes(recent)) // shown as "--", not a lifetime 83 m
    }

    @Test fun `window boundary and mixed recent history`() {
        val history = listOf(
            entry("inside", "2026-11-20T10:00:00Z", 60),
            entry("edge", "2026-10-23T12:00:00Z", 30),     // exactly 30 days before now: included
            entry("outside", "2026-10-23T11:59:00Z", 200),  // one minute earlier: excluded
            entry("bad-date", "not-a-date", 90),
        )
        val recent = homeRecentQualifyingSessions(history, now, ZoneOffset.UTC)
        assertEquals(setOf("inside", "edge"), recent.map { it.id }.toSet())
        assertEquals(45, homeAverageMinutes(recent))
    }

    @Test fun `plan day estimate uses only that day and hides when unknown`() {
        val history = listOf(entry("a", "2026-11-01T10:00:00Z", 50, "push"), entry("b", "2026-11-02T10:00:00Z", 90, "pull"))
        assertEquals(50, homePlanDayAverageMinutes(history, "push"))
        assertEquals(0, homePlanDayAverageMinutes(history, "legs"))
        assertEquals(0, homePlanDayAverageMinutes(history, null))
    }

    // ---- 003 History empty state
    @Test fun `fresh athlete keeps the first session prompt`() {
        val copy = historyEmptyStateCopy(hasAnyActivity = false, searchQuery = "", activityFilterLabel = null, exerciseFilter = null)
        assertEquals("No workouts yet", copy.headline); assertFalse(copy.resetsFilters)
    }

    @Test fun `sport filter hiding existing activities offers show all`() {
        val copy = historyEmptyStateCopy(hasAnyActivity = true, searchQuery = "", activityFilterLabel = "Run", exerciseFilter = null)
        assertEquals("No Run activities in this view", copy.headline)
        assertTrue(copy.resetsFilters); assertEquals("SHOW ALL", copy.ctaLabel)
        assertFalse(copy.body.contains("first session"))
    }

    @Test fun `search only and combined filters`() {
        val search = historyEmptyStateCopy(true, " squat ", null, null)
        assertEquals("No results for \"squat\"", search.headline); assertEquals("CLEAR SEARCH", search.ctaLabel)
        val combined = historyEmptyStateCopy(true, "x", "Walk", "Bench")
        assertEquals("No matching activities", combined.headline); assertEquals("SHOW ALL", combined.ctaLabel)
    }

    // ---- 005 PB comparison
    @Test fun `runner up label is explicit and zero is neutral`() {
        val fmt: (Double) -> String = { String.format(Locale.US, "%.0f kg", it) }
        assertEquals("e1RM +8 kg vs next best", personalBestRunnerUpLabel(8.0, fmt))
        assertEquals("Ties next-best e1RM", personalBestRunnerUpLabel(0.0, fmt))
        assertEquals("e1RM −3 kg vs next best", personalBestRunnerUpLabel(-3.0, fmt))
        assertFalse(personalBestRunnerUpLabel(0.0, fmt).contains("↑"))
    }

    @Test fun `pb date is a local calendar date without zone shifts`() {
        assertEquals("13 Aug 2026", personalBestDateLabel("2026-08-13", Locale.UK))
        assertEquals("garbage", personalBestDateLabel("garbage", Locale.UK))
    }

    // ---- 013 rendering fallback
    @Test fun `effective rendering mode exposes balanced for retained imported values`() {
        assertEquals("battery", renderingEffectiveMode("battery"))
        assertEquals("balanced", renderingEffectiveMode("balanced"))
        assertEquals("balanced", renderingEffectiveMode("performance-legacy"))
        assertEquals("balanced", renderingEffectiveMode(null))
    }

    // ---- 010 destructive scope copy matches clearCompletedWorkouts (all completed strength + all completed cardio)
    @Test fun `clear history copy names every deleted activity family`() {
        for (text in listOf(CLEAR_HISTORY_ROW_TEXT, CLEAR_HISTORY_CONFIRM_TEXT)) {
            assertTrue(text.contains("strength"))
            assertTrue(text.contains("walks"))
            assertTrue(text.contains("indoor machine"))
            assertTrue(text.contains("routes"))
        }
        assertTrue(CLEAR_HISTORY_CONFIRM_TEXT.contains("cannot be undone"))
    }

    // ---- 008 elevation follows the route unit; storage stays metres
    @Test fun `elevation uses metres for km and feet for miles`() {
        assertEquals("123 m", com.ironlog.app.ui.screens.cardio.cardioElevationText(123.4, com.ironlog.app.domain.cardio.CardioDistanceUnit.KILOMETERS))
        assertEquals("405 ft", com.ironlog.app.ui.screens.cardio.cardioElevationText(123.4, com.ironlog.app.domain.cardio.CardioDistanceUnit.MILES))
        assertEquals("0" to "ft", com.ironlog.app.ui.screens.cardio.cardioElevationParts(0.0, com.ironlog.app.domain.cardio.CardioDistanceUnit.MILES))
    }

    // ---- 012 editor time prefill matches its HH:MM:SS hint
    @Test fun `completed edit time text always has seconds`() {
        assertEquals("10:00:00", com.ironlog.app.ui.screens.history.completedEditTimeText(java.time.LocalTime.of(10, 0)))
        assertEquals("07:05:09", com.ironlog.app.ui.screens.history.completedEditTimeText(java.time.LocalTime.of(7, 5, 9, 500_000_000)))
    }

    // ---- 015 data hub reuse
    @Test fun `only argument free data hub routes already on the stack unwind`() {
        assertTrue(com.ironlog.app.navigation.dataHubShouldUnwind("BackupCenter", alreadyOnBackStack = true))
        assertFalse(com.ironlog.app.navigation.dataHubShouldUnwind("BackupCenter", alreadyOnBackStack = false))
        assertFalse(com.ironlog.app.navigation.dataHubShouldUnwind("DataPortability/strong", alreadyOnBackStack = true))
        assertFalse(com.ironlog.app.navigation.dataHubShouldUnwind("Privacy", alreadyOnBackStack = true))
    }

    // ---- 012 the parser accepts what the hint now says; DST repeated hour needs an explicit offset choice
    private val editOriginal get() = entry("edit", "2026-10-25T00:30:00Z", 45)
    private val berlin = java.time.ZoneId.of("Europe/Berlin")

    @Test fun `editor accepts minutes only time and keeps untouched instant exact`() {
        val untouched = com.ironlog.app.ui.screens.history.CompletedWorkoutEditDraft(editOriginal)
            .validated(editOriginal, "kg", now, berlin)
        assertEquals(editOriginal.date, untouched.date)
        val edited = com.ironlog.app.ui.screens.history.CompletedWorkoutEditDraft(editOriginal, mapOf("date" to "2026-11-01", "time" to "10:15"))
            .validated(editOriginal, "kg", now, berlin)
        assertEquals("2026-11-01T09:15:00Z", edited.date)
    }

    @Test fun `repeated dst hour uses the chosen offset`() {
        val second = com.ironlog.app.ui.screens.history.CompletedWorkoutEditDraft(editOriginal,
            mapOf("date" to "2026-10-25", "time" to "02:30:00", "offset" to "3600")).validated(editOriginal, "kg", now, berlin)
        assertEquals("2026-10-25T01:30:00Z", second.date)
    }
}