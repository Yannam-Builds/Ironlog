package com.ironlog.app.domain.intelligence

import org.junit.Assert.*
import org.junit.Test

class CloudRequestPolicyTest {
    @Test fun `reasoning families use completion token limits without temperature`() {
        listOf("o1", "o3-mini", "o4-mini", "gpt-5", "gpt-5.1", "openai/gpt-5-mini").forEach { model ->
            val options = CloudRequestPolicy.initial(model, true)
            assertTrue(model, options.completionTokenLimit)
            assertFalse(model, options.includeTemperature)
        }
        assertTrue(CloudRequestPolicy.initial("gpt-4o", false).includeTemperature)
    }
    @Test fun `only explicit parameter rejection permits compatibility retry`() {
        val options = CloudRequestPolicy.initial("custom", true)
        assertTrue(CloudRequestPolicy.retry(400, "Unsupported parameter: max_tokens", options)!!.completionTokenLimit)
        assertFalse(CloudRequestPolicy.retry(422, "temperature is not supported", options)!!.includeTemperature)
        assertFalse(CloudRequestPolicy.retry(400, "Unknown parameter response_format", options)!!.jsonMode)
        listOf(401, 403, 429, 500).forEach { status -> assertNull(CloudRequestPolicy.retry(status, "Unsupported temperature", options)) }
        assertNull(CloudRequestPolicy.retry(400, "Invalid API key", options))
        assertNull(CloudRequestPolicy.retry(400, "Unsupported model", options))
    }
    @Test fun `same rejected option never loops`() {
        val options = CloudRequestPolicy.initial("o3", false)
        assertNull(CloudRequestPolicy.retry(400, "Unsupported max_tokens", options))
        assertNull(CloudRequestPolicy.retry(400, "Unsupported temperature", options))
    }
    @Test fun `unavailable Nano cannot become a promised download or update`() {
        assertEquals(NanoAvailability.UNSUPPORTED, NanoAvailabilityPolicy.fromError(8, "NOT_AVAILABLE downloading"))
        assertEquals(NanoAvailability.UNSUPPORTED, NanoAvailabilityPolicy.fromError(999, "LLM feature not found"))
        assertEquals(NanoAvailability.NEEDS_SYSTEM_UPDATE, NanoAvailabilityPolicy.fromError(604, "update required"))
    }
}
