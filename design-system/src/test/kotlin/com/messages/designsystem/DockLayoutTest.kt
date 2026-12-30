package com.messages.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class DockLayoutTest {
    @Test fun normalDockUsesFourColumns() {
        assertEquals(4, dockColumnCount(4, 1f, 296f))
    }

    @Test fun largeTextAndNarrowWidthsUseTwoColumns() {
        assertEquals(2, dockColumnCount(4, 2f, 296f))
        assertEquals(2, dockColumnCount(4, 1f, 180f))
        assertEquals(1, dockColumnCount(4, 1f, 88f))
        assertEquals(2, dockColumnCount(4, 1.3f, 296f))
    }

    @Test fun emptyAndSingleItemInputsRemainSafe() {
        assertEquals(1, dockColumnCount(0, 1f, 296f))
        assertEquals(1, dockColumnCount(1, 2f, 296f))
    }

    @Test fun wideLandscapeGivesEachLargeLabelRoomOnOneRow() {
        assertEquals(4, dockColumnCount(4, 2f, 536f))
        assertEquals(2, dockColumnCount(4, 2f, 460f))
    }
}
