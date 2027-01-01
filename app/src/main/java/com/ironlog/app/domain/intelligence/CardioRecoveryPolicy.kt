package com.ironlog.app.domain.intelligence

/** Workload proxies only: no sensor intensity or individual muscle-head activation is inferred. */
internal data class CardioRecoveryModel(val label: String, val minutesPerDose: Double, val metersPerDose: Double?,
    val halfLifeHours: Double, val bodyFractions: Map<String, Double>) {
    fun regions(body: Boolean): Map<String, Double> = if (body) bodyFractions else
        bodyFractions.entries.groupBy { BODY_RECOVERY_GROUPS.getValue(it.key) }.mapValues { (_, entries) -> entries.sumOf { it.value } }
}

private val cardioLegFractions = mapOf("quads" to 0.35, "hamstrings" to 0.20, "glutes" to 0.25, "calves" to 0.20)
internal fun cardioRecoveryModel(sport: String): CardioRecoveryModel? = when (sport) {
    "RUN" -> CardioRecoveryModel("Run", 15.0, 3000.0, 24.0, cardioLegFractions)
    "BIKE" -> CardioRecoveryModel("Bike ride", 35.0, 12000.0, 18.0, cardioLegFractions)
    "WALK" -> CardioRecoveryModel("Walk", 45.0, 5000.0, 18.0, cardioLegFractions)
    "TREADMILL" -> CardioRecoveryModel("Treadmill · manual", 15.0, null, 24.0, cardioLegFractions)
    "STATIONARY_BIKE" -> CardioRecoveryModel("Stationary bike · manual", 35.0, null, 18.0, cardioLegFractions)
    "STAIRMASTER" -> CardioRecoveryModel("StairMaster · manual", 25.0, null, 24.0, mapOf("quads" to 0.4, "glutes" to 0.4, "calves" to 0.2))
    "ROWER" -> CardioRecoveryModel("Rower · manual", 30.0, null, 24.0, mapOf("quads" to 0.25, "hamstrings" to 0.15, "glutes" to 0.20, "lats" to 0.20, "upperBack" to 0.15, "biceps" to 0.05))
    else -> null
}
