package com.messages.app.ui.search

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SavedSearchesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SavedSearches.clear(context)
    }

    @Test
    fun `record saves and top returns recorded search terms`() {
        SavedSearches.record(context, listOf("OTP", "Bank"))
        SavedSearches.record(context, listOf("Delivery"))

        val top = SavedSearches.top(context)
        assertEquals(2, top.size)
        assertTrue(top.any { it == listOf("otp", "bank") })
        assertTrue(top.any { it == listOf("delivery") })
    }

    @Test
    fun `remove removes targeted search combo regardless of term order or casing`() {
        SavedSearches.record(context, listOf("OTP", "Bank"))
        SavedSearches.record(context, listOf("Delivery"))
        SavedSearches.record(context, listOf("Travel"))

        // Remove OTP Bank in reversed order with different case
        SavedSearches.remove(context, listOf("bank", "OTP"))

        val top = SavedSearches.top(context)
        assertEquals(2, top.size)
        assertTrue(top.none { it.contains("otp") && it.contains("bank") })
        assertTrue(top.any { it == listOf("delivery") })
        assertTrue(top.any { it == listOf("travel") })
    }

    @Test
    fun `clear removes all saved search history`() {
        SavedSearches.record(context, listOf("OTP"))
        SavedSearches.record(context, listOf("Delivery"))
        assertEquals(2, SavedSearches.top(context).size)

        SavedSearches.clear(context)
        assertTrue(SavedSearches.top(context).isEmpty())
    }

    @Test
    fun undoRestoresOriginalRankingMetadata() {
        SavedSearches.record(context, listOf("Bank"))
        SavedSearches.record(context, listOf("Bank"))
        SavedSearches.record(context, listOf("Travel"))
        val before = SavedSearches.top(context)
        val removed = SavedSearches.remove(context, listOf("BANK"))
        assertNotNull(removed)
        assertTrue(SavedSearches.restore(context, removed!!))
        assertEquals(before, SavedSearches.top(context))
    }

    @Test
    fun undoAfterClearDoesNotBringBackAnEntry() {
        SavedSearches.record(context, listOf("Bank"))
        val removed = SavedSearches.remove(context, listOf("bank"))!!
        SavedSearches.clear(context)
        SavedSearches.record(context, listOf("Travel"))
        assertFalse(SavedSearches.restore(context, removed))
        assertEquals(listOf(listOf("travel")), SavedSearches.top(context))
    }

    @Test
    fun undoDoesNotOverwriteANewlyRecordedMatchingEntry() {
        SavedSearches.record(context, listOf("Bank"))
        val removed = SavedSearches.remove(context, listOf("bank"))!!
        SavedSearches.record(context, listOf("BANK"))
        assertFalse(SavedSearches.restore(context, removed))
        assertEquals(listOf(listOf("bank")), SavedSearches.top(context))
    }

    @Test
    fun undoNeverEvictsAnotherEntryWhenHistoryIsFull() {
        repeat(20) { SavedSearches.record(context, listOf("term$it")) }
        val removed = SavedSearches.remove(context, listOf("term0"))!!
        SavedSearches.record(context, listOf("replacement"))
        assertFalse(SavedSearches.restore(context, removed))
        assertEquals(20, SavedSearches.top(context, 20).size)
    }
}
