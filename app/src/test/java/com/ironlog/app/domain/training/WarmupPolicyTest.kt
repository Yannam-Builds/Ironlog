package com.ironlog.app.domain.training

import com.ironlog.app.ui.screens.settings.PlateDto
import com.ironlog.app.ui.state.*
import org.junit.Assert.*
import org.junit.Test

class WarmupPolicyTest {
    @Test fun `regeneration excludes performed loads even if prescription reps change`() {
        val generated = listOf(WarmupTarget(20.0, 8), WarmupTarget(40.0, 5), WarmupTarget(60.0, 3))
        assertEquals(listOf(WarmupTarget(60.0, 3)), WarmupPolicy.pendingTargets(generated, listOf(20.0, 40.0000001)))
        assertEquals(generated, WarmupPolicy.pendingTargets(generated, emptyList()))
    }
    @Test fun `default prescription preserved with achievable ascending barbell loads`() {
        val result = WarmupPolicy.generate(100.0, WarmupPreset(), WarmupEquipment.BARBELL, 20.0,
            listOf(PlateDto(20.0, 1), PlateDto(10.0, 1), PlateDto(5.0, 1), PlateDto(1.25, 1)))
        assertEquals(listOf(8,5,3,1), result.map { it.reps })
        assertTrue(result.zipWithNext().all { (a,b) -> a.weightKg < b.weightKg })
        assertTrue(result.all { com.ironlog.app.util.calculatePlates(it.weightKg,20.0,listOf(PlateDto(20.0,1),PlateDto(10.0,1),PlateDto(5.0,1),PlateDto(1.25,1))).isValid })
    }
    @Test fun `empty inventory and small loads cannot invent plates`() {
        assertEquals(listOf(20.0), WarmupPolicy.generate(100.0, WarmupPreset(), WarmupEquipment.BARBELL,20.0,emptyList()).map { it.weightKg })
        assertTrue(WarmupPolicy.generate(15.0,WarmupPreset(),WarmupEquipment.BARBELL,20.0,emptyList()).isEmpty())
        assertEquals(listOf(15.0), WarmupPolicy.generate(25.0,WarmupPreset(),WarmupEquipment.BARBELL,15.0,emptyList()).map { it.weightKg })
    }
    @Test fun `dumbbell increments remove duplicates and never reach working load`() {
        val result = WarmupPolicy.generate(12.0,WarmupPreset(incrementKg=5.0),WarmupEquipment.DUMBBELL)
        assertEquals(listOf(5.0,10.0),result.map { it.weightKg })
    }
    @Test fun `converted pound inventory is achievable`() {
        val lb = 1.0/2.20462262185
        val stock = listOf(PlateDto(10*lb,2),PlateDto(5*lb,2))
        val result = WarmupPolicy.generate(95*lb,WarmupPreset(),WarmupEquipment.BARBELL,45*lb,stock)
        assertTrue(result.all { com.ironlog.app.util.calculatePlates(it.weightKg,45*lb,stock).isValid })
    }
    @Test(timeout = 2500) fun `dense nonstandard inventory yields bounded useful physical targets for both rounding policies`() {
        val stock = (0 until 100).map { PlateDto(0.101003 + it * 0.013117, 3) }
        listOf(WarmupRounding.NEAREST, WarmupRounding.DOWN).forEach { rounding ->
            val targets = WarmupPolicy.generate(40.0, WarmupPreset(rounding = rounding), WarmupEquipment.BARBELL, 10.0, stock)
            assertTrue("No useful warmup for $rounding", targets.any { it.weightKg > 10.0 })
            assertTrue(targets.all { it.weightKg < 40.0 })
            assertTrue(targets.zipWithNext().all { (a, b) -> a.weightKg < b.weightKg })

        }
    }
    @Test fun `bounded candidates respect nonstandard physical quantities`() {
        val stock = listOf(PlateDto(1.123457, 2), PlateDto(2.451973, 1), PlateDto(0.679013, 3))
        val achievable = buildList {
            for (a in 0..2) for (b in 0..1) for (c in 0..3)
                add(10.0 + 2 * (a * stock[0].weightKg + b * stock[1].weightKg + c * stock[2].weightKg))
        }
        WarmupRounding.entries.forEach { rounding ->
            val targets = WarmupPolicy.generate(25.0, WarmupPreset(rounding = rounding), WarmupEquipment.BARBELL, 10.0, stock)
            targets.forEach { target -> assertTrue(achievable.any { kotlin.math.abs(it - target.weightKg) < 1e-8 }) }
            if (rounding == WarmupRounding.DOWN) targets.zip(WarmupPreset().steps).forEach { (target, step) ->
                assertTrue(target.weightKg <= maxOf(10.0, 25 * step.percent / 100.0))
            }
        }
    }
    @Test fun `nearest pound targets retain actual inventory weights rather than grid rounding`() {
        val lb = 0.45359237
        val targets = WarmupPolicy.generate(95 * lb, WarmupPreset(rounding = WarmupRounding.NEAREST),
            WarmupEquipment.BARBELL, 45 * lb, listOf(PlateDto(10 * lb, 2), PlateDto(5 * lb, 2)))
        assertEquals(4, targets.size)
        listOf(45.0, 55.0, 65.0, 85.0).zip(targets).forEach { (pounds, target) ->
            assertEquals(pounds * lb, target.weightKg, 1e-10)
        }
    }

    @Test fun `invalid configurations rejected`() {
        assertThrows(IllegalArgumentException::class.java) { WarmupPreset(listOf(WarmupStep(110.0,8))).validated() }
        assertThrows(IllegalArgumentException::class.java) { WarmupPreset(incrementKg=Double.NaN).validated() }
    }
    @Test fun `regeneration replaces pending queue and preserves logged sets`() {
        val pending=PendingWarmup("a",20.0,8)
        var state=workoutReducer(WorkoutState(),WorkoutAction.QueueWarmups(0,listOf(pending)))
        state=workoutReducer(state,WorkoutAction.LogPendingWarmup(0,"a"))
        val logged=state.setLog
        state=workoutReducer(state,WorkoutAction.QueueWarmups(0,listOf(PendingWarmup("b",40.0,5))))
        assertEquals(logged,state.setLog)
        assertEquals("b",state.pendingWarmups[0]!!.single().id)
    }
}
