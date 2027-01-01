package com.ironlog.app.ui.viewmodel

import com.ironlog.app.domain.gamification.IronGrade
import org.junit.Assert.assertEquals
import org.junit.Test

class LedgerInitialPresentationTest {
    @Test fun unclaimedPresentationStartsUncalibratedInsteadOfAnObsoleteRank() {
        assertEquals(IronGrade.UNCALIBRATED.label, GamificationUiState().rank)
    }
}
