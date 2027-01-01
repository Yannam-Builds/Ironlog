package com.ironlog.app.data.plan

import com.ironlog.app.ui.model.*
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream

class PlanQrCodecTest {
    private val codec = PlanQrCodec()
    private fun plan(reps: String = "8-12") = UiPlan("p", "Hypertrophy & strength", days = listOf(
        UiPlanDay("d", "Day", exercises = listOf(UiPlanExercise("pe", "bench", "Bench", 3, reps, 90, notes = "Keep \"control\" & breathe")))))
    private fun compressed(text: String): String {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray())
    }
    @Test fun `versioned compressed payload preserves both range bounds and metadata`() {
        for (target in listOf("8-12", "8–12", "8")) {
            val payload = codec.encodeToPayload(plan(target))
            assertTrue(payload.startsWith("ironlog-plan:v1:"))
            assertTrue(payload.length <= PlanQrCodec.MAX_PAYLOAD_CHARS)
            val restored = codec.decode(payload)
            val exercise = restored.days.single().exercises.single()
            assertEquals(target, exercise.reps)
            assertEquals(3, exercise.sets)
            assertEquals("Keep \"control\" & breathe", exercise.notes)
            assertEquals("bench", exercise.exerciseId)
        }
    }
    @Test fun `historical raw gzip UiPlan and deep link remain readable`() {
        val old = compressed(Json.encodeToString(UiPlan.serializer(), plan("6–10")))
        assertEquals("6–10", codec.decode(old).days.single().exercises.single().reps)
        assertEquals("6–10", codec.decode("ironlog://import?plan=$old").days.single().exercises.single().reps)
    }
    @Test fun `bad compression versions and trailing data cannot become plans`() {
        for (value in listOf("", "not-valid!", "ironlog-plan:v2:abc", compressed("{}"), compressed("{\"name\":\"fake\"} trailing"), compressed("[]"))) {
            assertNull(codec.decodeFromPayload(value))
        }
        val unknown = PlanJsonCodec.encode(plan()).put("version", 999)
        assertNull(codec.decodeFromPayload("ironlog-plan:v1:" + compressed(unknown.toString())))
        val damaged = codec.encodeToPayload(plan()).dropLast(10)
        assertNull(codec.decodeFromPayload(damaged))
    }
    @Test fun `oversized encoded compressed expanded and deep payloads are bounded`() {
        assertNull(codec.decodeFromPayload("A".repeat(PlanQrCodec.MAX_PAYLOAD_CHARS + 1)))
        assertNull(codec.decodeFromPayload(compressed("x".repeat(PlanQrCodec.MAX_JSON_BYTES + 1))))
        assertNull(codec.decodeFromPayload(compressed("[".repeat(100) + "0" + "]".repeat(100))))
        val oversizedPlan = plan().copy(description = "x".repeat(PlanQrCodec.MAX_JSON_BYTES))
        assertThrows(IllegalArgumentException::class.java) { codec.encodeToPayload(oversizedPlan) }
    }
    @Test fun `excessive structure and skipped malformed exercises are rejected`() {
        val wire = PlanJsonCodec.encode(plan())
        wire.getJSONObject("plan").put("days", JSONArray().apply { repeat(32) { put(JSONObject().put("name", "Rest").put("exercises", JSONArray())) } })
        assertNull(codec.decodeFromPayload("ironlog-plan:v1:" + compressed(wire.toString())))
        val fractional = PlanJsonCodec.encode(plan())
        fractional.getJSONObject("plan").getJSONArray("days").getJSONObject(0).getJSONArray("exercises").getJSONObject(0).put("sets", 1.5)
        assertNull(codec.decodeFromPayload("ironlog-plan:v1:" + compressed(fractional.toString())))
        val malformed = PlanJsonCodec.encode(plan())
        malformed.getJSONObject("plan").getJSONArray("days").getJSONObject(0).getJSONArray("exercises").put("bad row")
        assertNull(codec.decodeFromPayload("ironlog-plan:v1:" + compressed(malformed.toString())))
    }
}
