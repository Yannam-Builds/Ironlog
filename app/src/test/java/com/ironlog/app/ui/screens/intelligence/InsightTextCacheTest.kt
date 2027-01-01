package com.ironlog.app.ui.screens.intelligence

import org.junit.Assert.*
import org.junit.Test

class InsightTextCacheTest {
    @Test fun `context changes and tabs never replay another explanation`() {
        val cache = InsightTextCache()
        val base = insightContextKey("workout", "ready", "day-a", "hypertrophy", "model-a", "kg")
        val changed = insightContextKey("workout", "fatigued", "day-a", "hypertrophy", "model-a", "kg")
        cache.put(base, "RECOVERY", "Take an easy day")
        assertNull(cache[changed, "RECOVERY"])
        assertNull(cache[base, "SPLIT"])
        assertEquals("Take an easy day", cache[base, "RECOVERY"])
    }
    @Test fun `blank responses stay retryable and cache is bounded`() {
        val cache = InsightTextCache()
        cache.put("blank", "RECOVERY", "  ")
        assertNull(cache["blank", "RECOVERY"])
        repeat(33) { cache.put("$it", "RECOVERY", "result $it") }
        assertNull(cache["0", "RECOVERY"])
        assertEquals("result 32", cache["32", "RECOVERY"])
        cache.remove("32", "RECOVERY")
        assertNull(cache["32", "RECOVERY"])
    }
}
