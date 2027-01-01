package com.ironlog.app.domain.training

import com.ironlog.app.domain.intelligence.*
import com.ironlog.app.ui.state.GhostSet
import org.junit.Assert.*
import org.junit.Test

class RepTargetTest {
    @Test fun `parses strict single and unicode ranges`() {
        assertEquals(RepTarget(8,12),RepTarget.parse("8–12"))
        assertEquals("8-12",RepTarget.parse(" 8 - 12 ")!!.toString())
        assertEquals(RepTarget(8,8),RepTarget.parse("8"))
        listOf("12-8","0","-8","8 seconds","1-2-3").forEach { assertNull(RepTarget.parse(it)) }
        assertNull(RepTarget.forTracking("60","duration"))
    }
    private fun sets(reps: List<Double>,rir: Double?=2.0)=reps.map { GhostSet(weight=100.0,reps=it,rir=rir) }
    @Test fun `range builds reps until every working set reaches upper bound`() {
        val advice=ProgressionRecommendationEngine.recommend(sets(listOf(12.0,11.0,9.0)),"weight_reps",3,8,repTarget=RepTarget(8,12))!!
        assertEquals(ProgressionAction.ADD_REPS,advice.action)
        assertEquals(100.0,advice.weightKg,0.0)
        assertTrue(advice.reps <= 12)
    }
    @Test fun `range increases smallest load without mandatory effort but respects recorded limits`() {
        val ready=sets(listOf(12.0,12.0,12.0))
        val advice=ProgressionRecommendationEngine.recommend(ready,"weight_reps",3,8,loadStepKg=2.5,repTarget=RepTarget(8,12))!!
        assertEquals(102.5,advice.weightKg,0.0); assertEquals(8,advice.reps)
        assertEquals(ProgressionAction.HOLD,ProgressionRecommendationEngine.recommend(sets(listOf(12.0,12.0,12.0),0.0),"weight_reps",3,8,repTarget=RepTarget(8,12))!!.action)
        assertEquals(ProgressionAction.ADD_LOAD,ProgressionRecommendationEngine.recommend(sets(listOf(12.0,12.0,12.0),null),"weight_reps",3,8,repTarget=RepTarget(8,12))!!.action)
        assertEquals(ProgressionAction.HOLD,ProgressionRecommendationEngine.recommend(ready,"weight_reps",3,8,loadStepKg=0.0,repTarget=RepTarget(8,12))!!.action)
    }
}
