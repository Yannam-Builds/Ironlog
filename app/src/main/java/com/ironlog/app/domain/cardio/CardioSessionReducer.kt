package com.ironlog.app.domain.cardio

/** Pure transitions. Persist the returned state and its new event atomically before publishing it. */
object CardioSessionReducer {
    fun apply(session: CardioSession, command: CardioCommand): CardioSession {
        if (command.sessionUid != session.sessionUid || command.commandUid.isBlank() ||
            command.commandUid in session.recentAppliedCommandUids || command.clock.elapsedRealtimeMs < 0) return session
        val last = session.events.lastOrNull()?.clock ?: session.preparedAt
        if (last != null && (if (last.bootCount == command.clock.bootCount)
                command.clock.elapsedRealtimeMs < last.elapsedRealtimeMs
            else command.clock.timestampEpochMs < last.timestampEpochMs)) return session
        val target = when (command.type) {
            CardioCommandType.START -> if (session.status == CardioStatus.PREPARING) CardioStatus.RECORDING else null
            CardioCommandType.PAUSE -> if (session.status in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) CardioStatus.PAUSED else null
            CardioCommandType.RESUME -> if (session.status in setOf(CardioStatus.PAUSED, CardioStatus.INTERRUPTED, CardioStatus.AUTOPAUSED)) CardioStatus.RECORDING else null
            CardioCommandType.AUTO_PAUSE -> if (session.status == CardioStatus.RECORDING) CardioStatus.AUTOPAUSED else null
            CardioCommandType.AUTO_RESUME -> if (session.status == CardioStatus.AUTOPAUSED) CardioStatus.RECORDING else null
            CardioCommandType.INTERRUPT -> if (session.status in setOf(CardioStatus.RECORDING, CardioStatus.PAUSED, CardioStatus.AUTOPAUSED)) CardioStatus.INTERRUPTED else null
            CardioCommandType.FINISH -> if (session.status in setOf(CardioStatus.RECORDING, CardioStatus.PAUSED, CardioStatus.INTERRUPTED, CardioStatus.AUTOPAUSED)) CardioStatus.FINALIZING else null
            CardioCommandType.COMPLETE -> if (session.status == CardioStatus.FINALIZING) CardioStatus.COMPLETED else null
            CardioCommandType.DISCARD -> if (session.status !in setOf(CardioStatus.COMPLETED, CardioStatus.DISCARDED)) CardioStatus.DISCARDED else null
        } ?: return session
        return session.copy(
            status = target,
            startedAt = if (command.type == CardioCommandType.START) command.clock else session.startedAt,
            endedAt = if (command.type in setOf(CardioCommandType.FINISH, CardioCommandType.DISCARD)) command.clock else session.endedAt,
            segmentIndex = session.segmentIndex + if (command.type in setOf(CardioCommandType.RESUME, CardioCommandType.AUTO_RESUME)) 1 else 0,
            events = session.events + CardioSessionEvent(session.sessionUid, command.commandUid, command.type, command.clock),
            recentAppliedCommandUids = (session.recentAppliedCommandUids + command.commandUid).takeLast(128),
        )
    }

    /** Samples delivered after a pause, finish or previous resume cannot enter the new segment. */
    fun acceptsSample(session: CardioSession, sessionUid: String, sample: CardioRouteSample): Boolean {
        if (sessionUid != session.sessionUid || session.status !in setOf(CardioStatus.RECORDING, CardioStatus.AUTOPAUSED)) return false
        val opened = session.events.lastOrNull { it.type in setOf(CardioCommandType.START, CardioCommandType.RESUME, CardioCommandType.AUTO_RESUME, CardioCommandType.AUTO_PAUSE) }?.clock ?: return false
        return opened.bootCount == sample.bootCount && sample.elapsedRealtimeMs >= opened.elapsedRealtimeMs
    }
}
