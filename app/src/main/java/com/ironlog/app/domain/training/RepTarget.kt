package com.ironlog.app.domain.training

/** A target is distinct from the numeric repetitions actually performed. */
data class RepTarget(val minimum: Int, val maximum: Int = minimum) {
    init { require(minimum in 1..1000 && maximum in minimum..1000) }
    override fun toString(): String = if (minimum == maximum) "$minimum" else "$minimum-$maximum"
    companion object {
        fun parse(text: String?): RepTarget? {
            val match = Regex("^\\s*(\\d{1,4})(?:\\s*[-–]\\s*(\\d{1,4}))?\\s*$").matchEntire(text.orEmpty()) ?: return null
            val low = match.groupValues[1].toIntOrNull() ?: return null
            val high = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: low
            return runCatching { RepTarget(low, high) }.getOrNull()
        }
        fun forTracking(text: String?, trackingType: String): RepTarget? =
            if (trackingType.trim().lowercase() in setOf("weight_reps", "reps", "reps_only", "bodyweight_reps", "bodyweight_plus_weight_reps", "weighted_bodyweight", "assisted_bodyweight")) parse(text) else null
    }
}
