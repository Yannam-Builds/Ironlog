package com.ironlog.app.domain.training

import kotlin.math.pow

/** Optional display estimates. Achieved rep records and the canonical PR ledger are independent. */
enum class OneRmFormula(val label: String) {
    EPLEY("Epley"), BRZYCKI("Brzycki"), LOMBARDI("Lombardi"), WEIGHT_DEPENDENT("Weight-dependent (2026)");
    fun estimate(weightKg: Double,reps: Double): Double? {
        if(!weightKg.isFinite() || weightKg<=0 || !reps.isFinite() || reps !in 1.0..30.0) return null
        if(reps==1.0) return weightKg
        return when(this) {
            EPLEY -> weightKg*(1+reps/30)
            BRZYCKI -> weightKg*36/(37-reps)
            LOMBARDI -> weightKg*reps.pow(.1)
            WEIGHT_DEPENDENT -> com.ironlog.app.domain.intelligence.WeightDependentOneRm.estimate(weightKg, reps) ?: return null
        }.takeIf { it.isFinite() && it>0 }
    }
    companion object {
        fun fromSetting(value: String?): OneRmFormula = entries.firstOrNull { it.name.equals(value,true) } ?: EPLEY
    }
}
