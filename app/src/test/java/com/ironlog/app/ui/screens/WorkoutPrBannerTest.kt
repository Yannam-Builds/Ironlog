package com.ironlog.app.ui.screens

import com.ironlog.app.ui.screens.workout.WorkoutPrBanner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutPrBannerTest {
    @Test fun earlierDismissalCannotClearANewerRecord() = runTest {
        val banner = WorkoutPrBanner(this)
        banner.show("first")
        advanceTimeBy(3000)
        banner.show("second")
        advanceTimeBy(1001)
        runCurrent()
        assertEquals("second", banner.message.value)
        advanceTimeBy(2999)
        runCurrent()
        assertNull(banner.message.value)
    }
}
