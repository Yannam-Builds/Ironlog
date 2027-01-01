package com.ironlog.app.domain.training

enum class RestContext { WORKING, WARMUP, DROP_TRANSITION, SUPERSET_MEMBER, SUPERSET_ROUND }
enum class RestSource { SESSION, PLAN, EXERCISE, APPLICATION }

/** Null inherits. Zero is an explicit no-rest rule. All values are seconds. */
data class RestDurations(
    val working: Int? = null,
    val warmup: Int? = null,
    val dropTransition: Int? = null,
    val supersetRound: Int? = null,
    val supersetMember: Int? = null,
) {
    init { require(listOfNotNull(working, warmup, dropTransition, supersetRound, supersetMember).all { it in 0..3600 }) }

    fun seconds(context: RestContext): Int? = when (context) {
        RestContext.WORKING -> working
        RestContext.WARMUP -> warmup
        RestContext.DROP_TRANSITION -> dropTransition
        RestContext.SUPERSET_ROUND -> supersetRound
        RestContext.SUPERSET_MEMBER -> supersetMember
    }

    fun with(context: RestContext, seconds: Int?): RestDurations = when (context) {
        RestContext.WORKING -> copy(working = seconds)
        RestContext.WARMUP -> copy(warmup = seconds)
        RestContext.DROP_TRANSITION -> copy(dropTransition = seconds)
        RestContext.SUPERSET_ROUND -> copy(supersetRound = seconds)
        RestContext.SUPERSET_MEMBER -> copy(supersetMember = seconds)
    }
}

data class ResolvedRest(val seconds: Int, val source: RestSource, val context: RestContext)

data class RestLoggingPolicy(
    val session: RestDurations,
    val plan: RestDurations,
    val exercise: RestDurations,
    val heavy: Boolean = false,
    val normalDefault: Int = 90,
    val heavyDefault: Int = 180,
) {
    fun seconds(context: RestContext): Int = RestPolicyResolver.resolve(context, session, plan, exercise,
        heavy, normalDefault, heavyDefault).seconds
}

object RestPolicyResolver {
    /** Evaluate immediately before committing the next set, using current retained counts. */
    fun completesRound(workingCounts: List<Int>, memberIndex: Int): Boolean =
        workingCounts.size >= 2 && memberIndex == workingCounts.lastIndex && workingCounts.all { it >= 0 } &&
            workingCounts.dropLast(1).all { it >= workingCounts.last() + 1 }

    fun context(setType: String, inSuperset: Boolean, lastMember: Boolean): RestContext = when {
        setType.equals("warmup", true) -> RestContext.WARMUP
        inSuperset && !lastMember -> RestContext.SUPERSET_MEMBER
        setType.equals("drop", true) || setType.equals("dropset", true) -> RestContext.DROP_TRANSITION
        inSuperset -> RestContext.SUPERSET_ROUND
        else -> RestContext.WORKING
    }

    /** Preserve the pre-upgrade plan minimum; do not reinterpret legacy zero as an explicit no-rest choice. */
    fun legacyPlan(seconds: Int?): RestDurations = RestDurations(working = seconds?.coerceIn(15, 900))

    fun resolve(
        context: RestContext,
        session: RestDurations = RestDurations(),
        plan: RestDurations = RestDurations(),
        exercise: RestDurations = RestDurations(),
        heavy: Boolean = false,
        normalDefault: Int = 90,
        heavyDefault: Int = 180,
    ): ResolvedRest {
        listOf(RestSource.SESSION to session, RestSource.PLAN to plan, RestSource.EXERCISE to exercise)
            .forEach { (source, values) -> values.seconds(context)?.let { return ResolvedRest(it, source, context) } }
        if (context == RestContext.SUPERSET_ROUND) {
            listOf(RestSource.SESSION to session, RestSource.PLAN to plan, RestSource.EXERCISE to exercise)
                .forEach { (source, values) -> values.working?.let { return ResolvedRest(it, source, context) } }
        }
        val seconds = when (context) {
            RestContext.WARMUP -> 45
            RestContext.DROP_TRANSITION, RestContext.SUPERSET_MEMBER -> 0
            else -> (if (heavy) heavyDefault else normalDefault).coerceIn(15, 900)
        }
        return ResolvedRest(seconds, RestSource.APPLICATION, context)
    }
}
