package com.messages.app.ui.chat

import com.messages.core.db.ConversationEntity
import com.messages.core.db.Spaces
import org.junit.Assert.assertEquals
import org.junit.Test

class ForwardDestinationsTest {
    @Test fun excludesLegacyLockedAndLockedSpaceRows() {
        val normal = ConversationEntity(threadId = 1, address = "+15550001")
        val legacyLocked = ConversationEntity(threadId = 2, address = "+15550002", locked = true)
        val lockedSpace = ConversationEntity(threadId = 3, address = "+15550003", space = Spaces.LOCKED)
        val another = ConversationEntity(threadId = 4, address = "+15550004")
        assertEquals(listOf(normal, another), forwardDestinations(listOf(normal, legacyLocked, lockedSpace, another)))
    }
}
