package com.messages.app.ui.home

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class DockScrollTest {

    @Test
    fun `scrolling down hides floating dock`() {
        val visible = calculateDockVisibility(currentlyVisible = true, deltaY = -25f)
        assertFalse("Scrolling down must hide the dock", visible)
    }

    @Test
    fun `scrolling up preserves floating dock visibility`() {
        val visible = calculateDockVisibility(currentlyVisible = false, deltaY = 25f)
        assertTrue("Scrolling up must keep dock visible", visible)
    }

    @Test
    fun `micro jitter preserves dock visibility`() {
        assertTrue(calculateDockVisibility(currentlyVisible = true, deltaY = -2f))
        assertFalse(calculateDockVisibility(currentlyVisible = false, deltaY = 3f))
    }

    @Test
    fun `reaching top of conversation list ensures dock is visible`() {
        val visible = calculateDockVisibility(currentlyVisible = false, deltaY = -50f, isTop = true)
        assertTrue("Reaching top of list must keep dock visible", visible)
    }

    @Test
    fun `small movements accumulate and reverse without a delayed switch`() {
        val scroll = DockScrollAccumulator()
        assertTrue(scroll.update(true, -3f, false))
        assertTrue(scroll.update(true, -3f, false))
        assertFalse(scroll.update(true, -3f, false))
        assertFalse(scroll.update(false, 4f, false))
        assertTrue(scroll.update(false, 4f, false))
        assertTrue(scroll.update(true, -4f, false))
        assertTrue(scroll.update(true, 4f, false))
    }
}
