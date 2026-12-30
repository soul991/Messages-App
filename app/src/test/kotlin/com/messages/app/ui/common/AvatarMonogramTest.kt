package com.messages.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class AvatarMonogramTest {
    @Test
    fun phoneNumbersAndNamesProduceConsistentMonograms() {
        assertEquals("9", avatarMonogram("+919000000001"))
        assertEquals("9", avatarMonogram("+919000000002"))
        assertEquals("1", avatarMonogram("+15550101001"))
        assertEquals("A", avatarMonogram("alex morgan"))
        assertEquals("S", avatarMonogram("  SBIINB"))
        assertEquals("?", avatarMonogram(""))
        assertEquals("?", avatarMonogram("   "))
        assertEquals("+", avatarMonogram("+++"))
    }
}
