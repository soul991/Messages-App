package com.messages.app.mms

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PendingMmsResetJournalTest {
    private lateinit var context: Context
    private val locked = "a".repeat(32)
    private val unknown = "b".repeat(32)
    private val normal = "c".repeat(32)

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun tearDown() {
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun interruptedPlanResumesWithoutLosingItsDeletionMarkers() {
        var journal = PendingMmsResetJournal(context)
        assertTrue(journal.begin(setOf(locked, unknown, normal)))
        assertTrue(journal.classify(locked, true))
        assertTrue(journal.classify(unknown, true))
        assertTrue(journal.classify(normal, false))
        assertTrue(journal.seal(setOf(locked, unknown, normal)))
        assertTrue(journal.deleted(locked))
        journal = PendingMmsResetJournal(context) // Simulated process reconstruction.
        assertEquals(PendingMmsResetJournal.DELETED, journal.read()!!.dispositions[locked])
        assertEquals(PendingMmsResetJournal.DELETE, journal.read()!!.dispositions[unknown])
        assertEquals(PendingMmsResetJournal.KEEP, journal.read()!!.dispositions[normal])
        assertFalse(journal.wiped())
        assertTrue(journal.deleted(unknown))
        assertTrue(journal.wiped())
        journal = PendingMmsResetJournal(context)
        assertTrue(journal.read()!!.wiped)
        assertTrue(journal.finish())
        assertNull(journal.read())
    }

    @Test fun newlyArrivedItemPreventsSealingUntilItIsClassified() {
        val journal = PendingMmsResetJournal(context)
        assertTrue(journal.begin(setOf(locked)))
        assertTrue(journal.classify(locked, true))
        assertFalse(journal.seal(setOf(locked, unknown)))
        assertTrue(journal.include(setOf(locked, unknown)))
        assertFalse(journal.seal(setOf(locked, unknown)))
        assertTrue(journal.classify(unknown, true))
        assertTrue(journal.seal(setOf(locked, unknown)))
        assertFalse(journal.seal(setOf(locked, unknown, normal)))
        assertTrue(journal.include(setOf(normal)))
        assertEquals(PendingMmsResetJournal.DELETE, journal.read()!!.dispositions[normal])
        assertTrue(journal.seal(setOf(locked, unknown, normal)))
    }

    @Test fun invalidJournalFailsClosed() {
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit()
            .putString("plan", "{broken").commit()
        try {
            PendingMmsResetJournal(context).begin(setOf(locked))
            fail("A corrupt reset plan must not be replaced")
        } catch (_: org.json.JSONException) { }
    }

    @Test fun impossibleDurableStatesDoNotAllowResetToResume() {
        val prefs = context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE)
        val invalidPlans = listOf(
            """{"version":1,"sealed":true,"wiped":false,"items":{"$unknown":"pending"}}""",
            """{"version":1,"sealed":false,"wiped":true,"items":{}}""",
            """{"version":1,"sealed":true,"wiped":true,"items":{"$locked":"delete"}}""",
        )
        for (invalid in invalidPlans) {
            assertTrue(prefs.edit().putString("plan", invalid).commit())
            try {
                PendingMmsResetJournal(context).read()
                fail("An inconsistent reset plan must fail closed")
            } catch (_: IllegalArgumentException) { }
            assertEquals(invalid, prefs.getString("plan", null))
        }
    }
}
