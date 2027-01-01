package com.ironlog.app.data.repository

import com.ironlog.app.domain.training.RestContext
import com.ironlog.app.domain.training.RestDurations
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

enum class RestEditScope { SESSION, EXERCISE, PLAN }

/** An editor owns immutable identities, never a list position that can be reused. */
data class RestEditorTarget(val workoutUid: String, val rowUid: String, val exerciseUid: String, val planRowUid: String?) {
    init { require(listOf(workoutUid, rowUid, exerciseUid).all(String::isNotBlank)) }
    fun matches(workout: String?, row: String?, exercise: String?, planRow: String?): Boolean =
        workout == workoutUid && row == rowUid && exercise == exerciseUid && planRow == planRowUid
}

/** Versioned settings reuse the existing portable AppSetting store; no ObjectBox IDs change. */
object RestPreferencesCodec {
    const val VERSION = 1
    fun encode(values: RestDurations): String = JSONObject().put("version", VERSION).apply {
        mapOf("working" to values.working, "warmup" to values.warmup,
            "dropTransition" to values.dropTransition, "supersetRound" to values.supersetRound,
            "supersetMember" to values.supersetMember).forEach { (key, value) ->
            if (value != null) put(key, value)
        }
    }.toString()

    fun decode(raw: String?): RestDurations {
        if (raw.isNullOrBlank()) return RestDurations()
        val json = JSONObject(raw)
        require(json.optInt("version", -1) == VERSION) { "Unsupported rest policy version" }
        fun seconds(key: String): Int? {
            if (!json.has(key) || json.isNull(key)) return null
            val value = json.get(key)
            require(value is Number && value.toDouble().isFinite() && value.toDouble() == value.toInt().toDouble()) { "Invalid rest duration" }
            return value.toInt()
        }
        return RestDurations(seconds("working"), seconds("warmup"), seconds("dropTransition"),
            seconds("supersetRound"), seconds("supersetMember"))
    }
}

class RestPreferencesRepository(private val settings: SettingsRepository = SettingsRepository()) {
    companion object { private val writes = Mutex() }
    private fun key(scope: String, uid: String): String {
        require(uid.isNotBlank())
        return "rest_policy_v1:$scope:$uid"
    }
    fun observationKeys(exerciseIds: Set<String>, planIds: Set<String>, workoutUid: String?): Set<String> =
        setOf("active_workout_id") + exerciseIds.filter(String::isNotBlank).map { key("exercise", it) } +
            planIds.filter(String::isNotBlank).map { key("plan", it) } +
            workoutUid?.takeIf(String::isNotBlank)?.let { setOf(key("session", it), "active_workout_rest_override_$it") }.orEmpty()
    suspend fun readExercise(uid: String): RestDurations = RestPreferencesCodec.decode(settings.getString(key("exercise", uid)))
    suspend fun readPlan(uid: String): RestDurations? = settings.getString(key("plan", uid))?.let(RestPreferencesCodec::decode)
    suspend fun readSession(workoutUid: String): Map<String, RestDurations> {
        return decodeSession(settings.getString(key("session", workoutUid)))
    }
    private fun decodeSession(raw: String?): Map<String, RestDurations> {
        if (raw == null) return emptyMap()
        val json = JSONObject(raw)
        require(json.optInt("version", -1) == RestPreferencesCodec.VERSION) { "Unsupported session rest policy version" }
        val rows = json.getJSONObject("rows")
        require(rows.length() <= 500) { "Too many session rest rules" }
        return rows.keys().asSequence().associateWith { RestPreferencesCodec.decode(rows.getJSONObject(it).toString()) }
    }

    /** Convert old index rules to row identities once, before any reorder/removal. */
    suspend fun migrateLegacySession(workoutUid: String, bindings: Map<Int, String>): Map<String, RestDurations> = writes.withLock {
        val stored = settings.getString(key("session", workoutUid))?.let(::JSONObject)
        val rows = readSession(workoutUid).toMutableMap()
        if (stored?.optBoolean("legacyMigrated", false) == true || bindings.isEmpty()) return@withLock rows
        val legacy = settings.getString("active_workout_rest_override_$workoutUid")?.takeIf(String::isNotBlank)?.let(::JSONObject)
        bindings.forEach { (index, uid) ->
            if (uid !in rows && legacy?.has(index.toString()) == true)
                rows[uid] = RestDurations(working = legacy.getInt(index.toString()).coerceIn(15, 900))
        }
        writeSession(workoutUid, rows)
        rows
    }
    private suspend fun writeSession(workoutUid: String, rows: Map<String, RestDurations>) {
        settings.setString(key("session", workoutUid), encodeSession(rows), "json")
    }
    private fun encodeSession(rows: Map<String, RestDurations>): String {
        require(rows.size <= 500)
        val encoded = JSONObject().put("version", RestPreferencesCodec.VERSION).put("legacyMigrated", true)
            .put("rows", JSONObject().apply {
                rows.forEach { (uid, values) -> put(uid, JSONObject(RestPreferencesCodec.encode(values))) }
            })
        return encoded.toString()
    }

    suspend fun saveForSession(workoutUid: String, rowUid: String, exerciseUid: String,
        context: RestContext, seconds: Int?, remember: Boolean) = writes.withLock {
        require(rowUid.isNotBlank())
        val sessionKey = key("session", workoutUid)
        val exerciseKey = key("exercise", exerciseUid)
        val keys = if (remember) setOf(sessionKey, exerciseKey) else setOf(sessionKey)
        settings.mutateJsonStrings(keys) { raw ->
            val rows = decodeSession(raw[sessionKey]).toMutableMap()
            rows[rowUid] = (rows[rowUid] ?: RestDurations()).with(context, seconds)
            val changed = mutableMapOf(sessionKey to encodeSession(rows))
            if (remember) changed[exerciseKey] = RestPreferencesCodec.encode(
                RestPreferencesCodec.decode(raw[exerciseKey]).with(context, seconds))
            changed
        }
    }

    /** Session ownership is checked in the same transaction as all policy writes. */
    suspend fun saveActiveSelection(target: RestEditorTarget, context: RestContext, seconds: Int?,
        scope: RestEditScope, legacyPlanSeconds: Int?) = writes.withLock {
        val sessionKey = key("session", target.workoutUid)
        val exerciseKey = key("exercise", target.exerciseUid)
        val planKey = if (scope == RestEditScope.PLAN) key("plan", requireNotNull(target.planRowUid)) else null
        val keys = when (scope) {
            RestEditScope.SESSION -> setOf(sessionKey)
            RestEditScope.EXERCISE -> setOf(sessionKey, exerciseKey)
            RestEditScope.PLAN -> setOf(requireNotNull(planKey))
        }
        settings.mutateJsonStrings(keys) { raw ->
            settings.validateRestEditorTargetBlocking(target, scope == RestEditScope.PLAN)
            if (planKey != null) {
                // The first context edit carries forward legacy working rest. Explicit
                // reset of working rest creates null inheritance instead of re-migration.
                val prior = raw[planKey]?.let(RestPreferencesCodec::decode)
                    ?: com.ironlog.app.domain.training.RestPolicyResolver.legacyPlan(legacyPlanSeconds)
                mapOf(planKey to RestPreferencesCodec.encode(prior.with(context, seconds)))
            } else {
                val rows = decodeSession(raw[sessionKey]).toMutableMap()
                rows[target.rowUid] = (rows[target.rowUid] ?: RestDurations()).with(context, seconds)
                val changed = mutableMapOf(sessionKey to encodeSession(rows))
                if (scope == RestEditScope.EXERCISE) changed[exerciseKey] = RestPreferencesCodec.encode(
                    RestPreferencesCodec.decode(raw[exerciseKey]).with(context, seconds))
                changed
            }
        }
    }

    suspend fun updateExercise(uid: String, context: RestContext, seconds: Int?): RestDurations = writes.withLock {
        val updated = readExercise(uid).with(context, seconds)
        settings.setString(key("exercise", uid), RestPreferencesCodec.encode(updated), "json")
        updated
    }
    suspend fun savePlan(uid: String, values: RestDurations) = writes.withLock {
        settings.setString(key("plan", uid), RestPreferencesCodec.encode(values), "json")
    }
    suspend fun updateSession(workoutUid: String, rowUid: String, context: RestContext, seconds: Int?): Map<String, RestDurations> = writes.withLock {
        require(rowUid.isNotBlank())
        val rows = readSession(workoutUid).toMutableMap()
        rows[rowUid] = (rows[rowUid] ?: RestDurations()).with(context, seconds)
        writeSession(workoutUid, rows)
        rows
    }
}
