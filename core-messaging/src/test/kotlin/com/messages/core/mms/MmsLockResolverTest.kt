package com.messages.core.mms

import org.junit.Assert.assertEquals
import org.junit.Test

class MmsLockResolverTest {
    private val locked = MmsLockResolver.Decision.LOCKED
    private val normal = MmsLockResolver.Decision.NORMAL
    private val unknown = MmsLockResolver.Decision.UNKNOWN

    @Test fun routesKnownLockedAndNormalSenders() {
        assertEquals(locked, MmsLockResolver.resolve("+1 (555) 000-1111", listOf("15550001111"), true))
        assertEquals(normal, MmsLockResolver.resolve("+15550002222", listOf("+15550001111"), true))
        assertEquals(normal, MmsLockResolver.resolve("+15550002222", emptyList(), true))
    }

    @Test fun groupOrderDoesNotChangeLockedRoute() {
        assertEquals(locked, MmsLockResolver.resolve("+15550001111;+15550002222", listOf("15550001111;+15550003333", "15550002222;15550001111"), true))
    }

    @Test fun incompleteOrOverlappingGroupsRemainPrivate() {
        assertEquals(unknown, MmsLockResolver.resolve("+15550001111;+15550003333", listOf("+15550001111;+15550002222"), true))
        assertEquals(unknown, MmsLockResolver.resolve("5550001111", listOf("+15550001111"), true))
        assertEquals(unknown, MmsLockResolver.resolve("unknown", emptyList(), true))
        assertEquals(unknown, MmsLockResolver.resolve("+15550001111", emptyList(), false))
        assertEquals(unknown, MmsLockResolver.resolve("+15550001111;", emptyList(), true))
    }

    @Test fun ambiguousAlphanumericAliasesRemainPrivate() {
        assertEquals(unknown, MmsLockResolver.resolve("VM-BANK", listOf("AB-BANK"), true))
        assertEquals(locked, MmsLockResolver.resolve("vm-bank", listOf("VM-BANK"), true))
    }
}
