package com.ironlog.app.data.repository

import com.ironlog.app.domain.cardio.CardioDistanceUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class CardioSettingsPolicyTest {
    @Test fun `weight defaults apply only until explicit cardio preference exists`() {
        assertEquals(CardioDistanceUnit.MILES, resolveCardioDistanceUnit(null, """{"weightUnit":"lbs"}"""))
        assertEquals(CardioDistanceUnit.KILOMETERS, resolveCardioDistanceUnit(null, """{"weightUnit":"kg"}"""))
        assertEquals(CardioDistanceUnit.KILOMETERS, resolveCardioDistanceUnit("KILOMETERS", """{"weightUnit":"lbs"}"""))
        assertEquals(CardioDistanceUnit.MILES, resolveCardioDistanceUnit("MILES", """{"weightUnit":"kg"}"""))
        assertEquals(CardioDistanceUnit.KILOMETERS, resolveCardioDistanceUnit(null, "malformed"))
        assertEquals(CardioDistanceUnit.KILOMETERS, resolveCardioDistanceUnit("invalid", """{"weightUnit":"lbs"}"""))
    }
}
