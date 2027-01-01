package com.ironlog.app.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabBarScrollTest {
    @Test fun `bar needs deliberate scrolling in either direction`() {
        val scroll = TabBarScrollState()
        assertFalse(scroll.scrollBy(-11f))
        assertFalse(scroll.scrollBy(-10f))
        assertTrue(scroll.scrollBy(-11f))
        assertTrue(scroll.scrollBy(6f))
        assertTrue(scroll.scrollBy(5f))
        assertFalse(scroll.scrollBy(5f))
    }

    @Test fun `changing direction clears accumulated travel`() {
        val scroll = TabBarScrollState()
        assertFalse(scroll.scrollBy(-25f))
        assertFalse(scroll.scrollBy(3f))
        assertFalse(scroll.scrollBy(-19f))
        assertTrue(scroll.scrollBy(-13f))
        assertTrue(scroll.scrollBy(10f))
        assertTrue(scroll.scrollBy(-2f))
        assertTrue(scroll.scrollBy(10f))
        assertFalse(scroll.scrollBy(6f))
    }

    @Test fun `reset restores labels and clears travel`() {
        val scroll = TabBarScrollState()
        assertTrue(scroll.scrollBy(-45f))
        scroll.reset()
        assertFalse(scroll.scrollBy(-1f))
        assertFalse(scroll.scrollBy(-30f))
        assertTrue(scroll.scrollBy(-1f))
    }
}
