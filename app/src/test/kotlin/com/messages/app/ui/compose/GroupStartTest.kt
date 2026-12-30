package com.messages.app.ui.compose

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupStartTest {
    @Test fun groupRequiresAtLeastTwoRecipients() {
        assertFalse(canStartGroup(0))
        assertFalse(canStartGroup(1))
        assertTrue(canStartGroup(2))
        assertTrue(canStartGroup(3))
    }
}
