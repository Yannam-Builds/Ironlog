package com.ironlog.app.services.location

import com.ironlog.app.domain.cardio.CardioRouteSample
import kotlinx.coroutines.flow.Flow

sealed interface CardioLocationEvent {
    data class Samples(val samples: List<CardioRouteSample>) : CardioLocationEvent
    data class Availability(val available: Boolean) : CardioLocationEvent
    data class Failure(val explanation: String) : CardioLocationEvent
}

/** Live route tracking prefers immediate delivery over batching; requested rate is not an accuracy guarantee. */
data class CardioLocationConfig(val intervalMs: Long = 1000, val minimumIntervalMs: Long = 1000, val maxBatchDelayMs: Long = 0)

/** Cold flow: collecting owns one subscription; cancellation removes every callback. */
fun interface CardioLocationSource {
    fun events(config: CardioLocationConfig): Flow<CardioLocationEvent>
}
