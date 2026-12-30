package com.messages.core.mms

import org.junit.Assert.*
import org.junit.Test

class IncomingMmsParticipantsTest {
    @Test fun buildsDirectAndGroupAddressesWithoutOwnSim() {
        assertEquals(IncomingMmsParticipants.Known("+15550001111", "+15550001111"),
            IncomingMmsParticipants.resolve("+15550001111", null, emptyList(), null))
        assertEquals(IncomingMmsParticipants.Known("+15550001111", "+15550001111;+15550002222"),
            IncomingMmsParticipants.resolve("+15550001111", null,
                listOf("+15550009999", "+15550002222", "+15550001111"), listOf("+1 (555) 000-9999")))
    }

    @Test fun missingSimIdentityRetainsRecipientsForConservativeLockMatching() {
        val unresolved = IncomingMmsParticipants.resolve("+15550001111", null, listOf("+15550009999"), null)!!
        assertEquals("+15550001111;+15550009999", unresolved.threadAddress)
        assertEquals(MmsLockResolver.Decision.UNKNOWN,
            MmsLockResolver.resolve(unresolved.threadAddress, listOf("+15550001111"), true))
        assertEquals(MmsLockResolver.Decision.NORMAL,
            MmsLockResolver.resolve(unresolved.threadAddress, emptyList(), true))
    }

    @Test fun ambiguousSimIdentityDoesNotGuessGroupMembership() {
        assertNull(IncomingMmsParticipants.resolve("+15550001111", null, listOf("5550009999"), listOf("+15550009999")))
        assertNull(IncomingMmsParticipants.resolve("+15550001111", null, listOf("+15550009999"), listOf("")))
    }

    @Test fun unknownSenderAndMalformedRecipientsStayUnknown() {
        assertNull(IncomingMmsParticipants.resolve(null, null, emptyList(), emptyList()))
        assertNull(IncomingMmsParticipants.resolve("Unknown MMS sender", null, emptyList(), emptyList()))
        assertNull(IncomingMmsParticipants.resolve("+15550001111", null, listOf("bad;split"), emptyList()))
        assertEquals(IncomingMmsParticipants.Known("BANK42", "BANK42"),
            IncomingMmsParticipants.resolve(null, "BANK42", emptyList(), emptyList()))
    }
}
