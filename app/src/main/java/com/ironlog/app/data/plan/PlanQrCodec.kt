package com.ironlog.app.data.plan

import com.ironlog.app.data.model.FullPlanObject
import com.ironlog.app.ui.model.UiPlan
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Portable QR text contract, independent of any camera or image renderer. New payloads compress
 * the existing plan-file JSON, so ranges and custom exercise definitions have one wire format.
 * Historical URL-base64 GZIP(UiPlan JSON), including its import-link wrapper, remains readable.
 */
class PlanQrCodec {
    companion object {
        const val PREFIX = "ironlog-plan:v1:"
        /** Maximum byte-mode QR capacity at version 40/L; output consists entirely of ASCII. */
        const val MAX_PAYLOAD_CHARS = 2953
        const val MAX_JSON_BYTES = 256 * 1024
        private const val LEGACY_LINK = "ironlog://import?plan="
        private const val MAX_DEPTH = 32
    }

    fun encodeToPayload(plan: UiPlan): String {
        val text = PlanJsonCodec.encode(plan).toString()
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_JSON_BYTES) { "Plan is too large for QR sharing. Use a JSON file." }
        decodePlan(text, versioned = true)
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(bytes) }
        val payload = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(output.toByteArray())
        require(payload.length <= MAX_PAYLOAD_CHARS) { "Plan is too large for a single QR code. Use a JSON file." }
        return payload
    }

    /** Null is convenient for scanning callers; [decode] exposes the validation error to editors. */
    fun decodeFromPayload(payload: String): FullPlanObject? = runCatching { decode(payload) }.getOrNull()

    fun decode(payload: String): FullPlanObject {
        require(payload.isNotBlank() && payload.length <= MAX_PAYLOAD_CHARS) { "Invalid or oversized plan QR payload" }
        val raw = if (payload.startsWith(LEGACY_LINK)) {
            java.net.URLDecoder.decode(payload.removePrefix(LEGACY_LINK), "UTF-8")
        } else payload
        val versioned = raw.startsWith("ironlog-plan:")
        require(!versioned || raw.startsWith(PREFIX)) { "Unsupported plan QR version" }
        val encoded = if (versioned) raw.removePrefix(PREFIX) else raw
        require(encoded.matches(Regex("[A-Za-z0-9_-]+={0,2}"))) { "Invalid plan QR encoding" }
        val compressed = Base64.getUrlDecoder().decode(encoded)
        val output = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(compressed)).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= MAX_JSON_BYTES) { "Expanded plan QR exceeds its safe size" }
                output.write(buffer, 0, count)
            }
        }
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return decodePlan(decoder.decode(ByteBuffer.wrap(output.toByteArray())).toString(), versioned)
    }

    private fun decodePlan(text: String, versioned: Boolean): FullPlanObject {
        // Check nesting BEFORE org.json parses it, so a tiny compressed nesting bomb cannot recurse.
        var depth = 0
        var quoted = false
        var escaped = false
        text.forEach { char ->
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '[', '{' -> { depth++; require(depth <= MAX_DEPTH) { "Plan QR nesting exceeds its safe limit" } }
                ']', '}' -> { depth--; require(depth >= 0) { "Invalid plan JSON" } }
            }
        }
        require(!quoted && depth == 0) { "Incomplete plan JSON" }
        val parser = JSONTokener(text)
        val root = JSONObject(parser)
        require(parser.nextClean() == '\u0000') { "Unexpected content after plan JSON" }
        if (versioned || root.has("type") || root.has("version")) {
            require(root.optString("type") == PlanJsonCodec.TYPE && root.opt("version") == PlanJsonCodec.VERSION) {
                "Unsupported plan JSON version"
            }
            require(root.optJSONObject("plan") != null) { "Missing plan" }
        } else require(root.has("id") && root.optJSONArray("days") != null) { "Not a historical IronLog plan" }
        val rawPlan = root.optJSONObject("plan") ?: root
        val rawDays = rawPlan.optJSONArray("days") ?: throw IllegalArgumentException("Missing plan days")
        require(rawDays.length() in 1..31)
        var exerciseCount = 0
        for (dayIndex in 0 until rawDays.length()) {
            val day = rawDays.getJSONObject(dayIndex)
            val exercises = day.optJSONArray("exercises") ?: throw IllegalArgumentException("Missing day exercises")
            require(exercises.length() <= 100)
            exerciseCount += exercises.length()
            require(exerciseCount <= 500)
            for (exerciseIndex in 0 until exercises.length()) {
                val exercise = exercises.getJSONObject(exerciseIndex)
                fun integer(key: String, minimum: Long, maximum: Long) {
                    if (!exercise.has(key)) return
                    val value = exercise.get(key)
                    require(value is Number) { "Plan QR $key must be numeric" }
                    val integer = try { java.math.BigDecimal(value.toString()).longValueExact() }
                    catch (error: ArithmeticException) { throw IllegalArgumentException("Plan QR $key must be integral", error) }
                    require(integer in minimum..maximum) { "Plan QR $key is outside its valid range" }
                }
                integer("sets", 1, 1000)
                listOf("restSeconds", "rest_seconds", "rest").forEach { integer(it, 0, 86400) }
            }
        }
        val decoded = PlanJsonCodec.decodeWithReport(root.toString())
        require(decoded.skipped == 0 && decoded.plans.size == 1) { "Plan QR contains invalid rows" }
        return decoded.plans.single().also { plan ->
            fun bounded(value: String?, maximum: Int) { require(value == null || value.length <= maximum) { "Plan QR text is too long" } }
            bounded(plan.name, 256); bounded(plan.goal, 256); bounded(plan.description, 16384)
            require(!plan.name.isNullOrBlank() && plan.days.size in 1..31) { "Plan QR needs between one and 31 days" }
            require(plan.days.sumOf { it.exercises.size } in 1..500) { "Plan QR needs between one and 500 exercises" }
            plan.days.forEach { day ->
                bounded(day.name, 256); bounded(day.color, 32)
                require(day.exercises.size <= 100) { "Too many exercises in one plan day" }
                day.exercises.forEach { exercise ->
                    bounded(exercise.exerciseId, 256); bounded(exercise.name, 256)
                    bounded(exercise.reps, 128); bounded(exercise.notes, 16384); bounded(exercise.supersetGroup, 128)
                    require(!exercise.exerciseId.isNullOrBlank() || !exercise.name.isNullOrBlank())
                    require((exercise.sets ?: 0) in 1..1000 && (exercise.restSeconds ?: -1) in 0..86400)
                    exercise.definition?.let { definition ->
                        require(definition.secondaryMuscles.size <= 100)
                        listOf(definition.primaryMuscle, definition.equipment, definition.category, definition.trackingType,
                            definition.movementPattern, definition.difficulty).forEach { bounded(it, 256) }
                        bounded(definition.notes, 16384)
                        definition.secondaryMuscles.forEach { bounded(it, 256) }
                    }
                }
            }
        }
    }
}
