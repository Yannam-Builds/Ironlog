package com.ironlog.app.domain.intelligence

import org.junit.Assert.*
import org.junit.Test

class WorkoutRecommendationPresentationTest {
    private val engine = WorkoutSuggestionEngine()

    @Test fun missingEvidenceIsVisibleInTheHeadlineAndRetainedInTheExplanation() {
        val recommendation = engine.recommendation(emptyMap(), "Upper", listOf("Bench press"))
        assertEquals("Limited recovery evidence", recommendation.headline)
        assertTrue(recommendation.explanation.contains("insufficient recovery evidence"))
        assertTrue(recommendation.explanation.contains("lowers confidence"))
        assertEquals(engine.recommendationBlurb(emptyMap(), "Upper", listOf("Bench press")), recommendation.explanation)
    }

    @Test fun partialCoverageDoesNotProduceAnUnqualifiedRecoveryHeadline() {
        val recommendation = engine.recommendation(mapOf("Push" to 1.0), "Upper", listOf("Bench press", "Unknown", "Unknown too"))
        assertEquals("Limited recovery evidence", recommendation.headline)
        assertTrue(recommendation.explanation.contains("lowers confidence"))
    }

    @Test fun recoveredAndFatiguedHeadlinesRetainEstimatedLoadCaveat() {
        val exercises = listOf("Bench press")
        val recovered = engine.recommendation(mapOf("Push" to 0.9), "Upper", exercises)
        val fatigued = engine.recommendation(mapOf("Push" to 0.3), "Upper", exercises)
        assertEquals("Well recovered · estimated", recovered.headline)
        assertEquals("Overlaps fatigued regions", fatigued.headline)
        assertTrue(recovered.explanation.contains("estimated training load"))
        assertTrue(fatigued.explanation.contains("estimated training load"))
    }
}
