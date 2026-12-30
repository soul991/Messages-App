package com.messages.app.mms

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PendingMmsResetCoordinatorTest {
    private class FakeReset : PendingMmsResetBackend {
        val routes = linkedMapOf("locked" to DurableMmsRoute.LOCKED, "unknown" to DurableMmsRoute.UNKNOWN, "normal" to DurableMmsRoute.NORMAL)
        val unclassified = routes.keys.toMutableSet()
        val marked = linkedSetOf<String>()
        val privateCopies = routes.keys.toMutableSet()
        val pdus = routes.keys.toMutableSet()
        val records = routes.keys.toMutableSet()
        var begun = false
        var wiped = false
        var completed = false
        var interruptAfterPrivateDelete = false
        override suspend fun beginOrResume(): Boolean { begun = true; return true }
        override suspend fun unclassified() = unclassified.toList()
        override suspend fun route(token: String) = routes.getValue(token)
        override suspend fun recordDisposition(token: String, delete: Boolean): Boolean {
            if (delete) marked += token
            unclassified -= token
            return true
        }
        override suspend fun sealPlan() = unclassified.isEmpty()
        override suspend fun nextDeletion() = marked.firstOrNull()
        override suspend fun deleteMarked(token: String): Boolean {
            privateCopies -= token
            if (interruptAfterPrivateDelete) { interruptAfterPrivateDelete = false; error("invented interruption") }
            pdus -= token
            records -= token
            marked -= token
            return true
        }
        override suspend fun wipeLockedSpace(): Boolean { wiped = true; return true }
        override suspend fun finish(): Boolean { completed = true; return true }
    }

    @Test fun cancelDoesNotBeginOrDeleteAnything() = runTest {
        val store = FakeReset()
        assertEquals(PendingResetResult.CANCELLED, PendingMmsResetCoordinator(store).run(false))
        assertFalse(store.begun); assertFalse(store.wiped)
        assertEquals(store.routes.keys, store.privateCopies)
        assertEquals(store.routes.keys, store.pdus)
        assertEquals(store.routes.keys, store.records)
    }

    @Test fun confirmedResetDeletesLockedAndUnknownButKeepsNormal() = runTest {
        val store = FakeReset()
        assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(store).run(true))
        assertEquals(setOf("normal"), store.privateCopies)
        assertEquals(setOf("normal"), store.pdus)
        assertEquals(setOf("normal"), store.records)
        assertTrue(store.wiped); assertTrue(store.completed)
    }

    @Test fun interruptionCannotResurrectDeletedPendingItems() = runTest {
        val store = FakeReset().apply { interruptAfterPrivateDelete = true }
        assertEquals(PendingResetResult.RETRY, PendingMmsResetCoordinator(store).run(true))
        assertFalse(store.wiped)
        assertTrue(store.marked.contains("locked"))
        assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(store).run(true))
        assertEquals(setOf("normal"), store.privateCopies)
        assertEquals(setOf("normal"), store.pdus)
        assertEquals(setOf("normal"), store.records)
    }
}
