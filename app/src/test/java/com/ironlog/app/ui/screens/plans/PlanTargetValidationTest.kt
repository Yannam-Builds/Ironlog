package com.ironlog.app.ui.screens.plans

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlanTargetValidationTest {
    @Test fun `rep target accepts single counts and ordered ranges`() {
        listOf("8", "8-12", "8–12", " 8 - 12 ").forEach {
            assertNull(planTargetInputError(it, "weight_reps"))
        }
    }

    @Test fun `incomplete invalid and reversed rep targets explain rejection`() {
        listOf("", "8-", "abc", "12-8", "0", "1001", "8.5").forEach {
            assertNotNull(planTargetInputError(it, "weight_reps"))
        }
    }

    @Test fun `duration accepts finite positive seconds instead of ranges`() {
        listOf("30", "30.5").forEach { assertNull(planTargetInputError(it, "duration")) }
        listOf("", "0", "-1", "NaN", "Infinity", "30-60").forEach {
            assertNotNull(planTargetInputError(it, "duration_distance"))
        }
    }
}
