package com.ironlog.app.domain.training

import org.junit.Assert.*
import org.junit.Test

class RestPolicyResolverTest {
    @Test fun `only a completed round starts round rest and queued extra last-member sets do not repeat it`() {
        assertFalse(RestPolicyResolver.completesRound(listOf(0, 0), 1))
        assertTrue(RestPolicyResolver.completesRound(listOf(1, 0), 1))
        assertFalse(RestPolicyResolver.completesRound(listOf(1, 1), 1))
        assertFalse(RestPolicyResolver.completesRound(listOf(1, 0), 0))
        assertTrue(RestPolicyResolver.completesRound(listOf(2, 1), 1))
    }
    @Test fun `a context-specific round rule wins before unrelated normal rest is inherited`() {
        assertEquals(120, RestPolicyResolver.resolve(RestContext.SUPERSET_ROUND,
            plan = RestDurations(working = 180), exercise = RestDurations(supersetRound = 120)).seconds)
    }

    @Test fun `explicit zero overrides inherited and independent set type policies`() {
        val saved = RestDurations(working = 150, warmup = 45, dropTransition = 0)
        assertEquals(150, RestPolicyResolver.resolve(RestContext.WORKING, exercise = saved).seconds)
        assertEquals(45, RestPolicyResolver.resolve(RestContext.WARMUP, exercise = saved).seconds)
        assertEquals(0, RestPolicyResolver.resolve(RestContext.DROP_TRANSITION, exercise = saved).seconds)
        assertEquals(0, RestPolicyResolver.resolve(RestContext.WORKING, session = RestDurations(working = 0), exercise = saved).seconds)
    }

    @Test fun `session plan exercise then application precedence applies within selected context`() {
        val session = RestDurations(warmup = 30)
        val plan = RestDurations(working = 180)
        val saved = RestDurations(working = 150, warmup = 45)
        assertEquals(RestSource.SESSION, RestPolicyResolver.resolve(RestContext.WARMUP, session, plan, saved).source)
        assertEquals(RestSource.PLAN, RestPolicyResolver.resolve(RestContext.WORKING, session, plan, saved).source)
        assertEquals(45, RestPolicyResolver.resolve(RestContext.WARMUP, plan = plan, exercise = saved).seconds)
    }

    @Test fun `intermediate superset member suppresses working rest and last member uses round policy`() {
        val saved = RestDurations(working = 150, supersetRound = 120)
        assertEquals(0, RestPolicyResolver.resolve(RestContext.SUPERSET_MEMBER, exercise = saved).seconds)
        assertEquals(120, RestPolicyResolver.resolve(RestContext.SUPERSET_ROUND, exercise = saved).seconds)
        assertEquals(150, RestPolicyResolver.resolve(RestContext.SUPERSET_ROUND, exercise = RestDurations(working = 150)).seconds)
    }

    @Test fun `absent preferences preserve normal heavy warmup and drop defaults`() {
        assertEquals(90, RestPolicyResolver.resolve(RestContext.WORKING).seconds)
        assertEquals(180, RestPolicyResolver.resolve(RestContext.WORKING, heavy = true).seconds)
        assertEquals(45, RestPolicyResolver.resolve(RestContext.WARMUP).seconds)
        assertEquals(0, RestPolicyResolver.resolve(RestContext.DROP_TRANSITION).seconds)
    }

    @Test fun `legacy plan zero retains prior minimum while explicit new zero is no rest`() {
        assertEquals(15, RestPolicyResolver.legacyPlan(0).working)
        assertEquals(0, RestPolicyResolver.resolve(RestContext.WORKING, plan = RestDurations(working = 0)).seconds)
        assertEquals(90, RestPolicyResolver.resolve(RestContext.WORKING, plan = RestDurations()).seconds)
    }

    @Test fun `context is selected before fallback and impossible durations are rejected`() {
        assertEquals(RestContext.SUPERSET_MEMBER, RestPolicyResolver.context("drop", true, false))
        assertEquals(RestContext.SUPERSET_ROUND, RestPolicyResolver.context("normal", true, true))
        assertEquals(RestContext.WARMUP, RestPolicyResolver.context("warmup", true, false))
        assertEquals(RestContext.DROP_TRANSITION, RestPolicyResolver.context("drop", false, true))
        assertThrows(IllegalArgumentException::class.java) { RestDurations(working = -1) }
        assertThrows(IllegalArgumentException::class.java) { RestDurations(warmup = 3601) }
    }
}
