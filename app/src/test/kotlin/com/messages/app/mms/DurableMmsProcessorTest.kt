package com.messages.app.mms

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class DurableMmsProcessorTest {
    private data class FakePdu(val address: String, val audio: ByteArray)
    private class Store(var route: DurableMmsRoute) : DurableMmsBackend<FakePdu, String> {
        var privatePdu: FakePdu? = FakePdu("+15550001111;+15550002222", byteArrayOf(1, 2, 3))
        val saved = mutableMapOf<String, Pair<DurableMmsRoute, FakePdu>>()
        var sharedWrites = 0
        var failSave = false
        var failVerify = false
        var crashAfterSave = false
        var failCleanup = false
        var cleanupCalls = 0
        override suspend fun load(token: String): FakePdu? = privatePdu
        override suspend fun route(pdu: FakePdu) = route
        override suspend fun saveLocked(token: String, pdu: FakePdu): String? = save(token, pdu, DurableMmsRoute.LOCKED)
        override suspend fun saveNormal(token: String, pdu: FakePdu): String? = save(token, pdu, DurableMmsRoute.NORMAL)
        private fun save(token: String, pdu: FakePdu, kind: DurableMmsRoute): String? {
            if (failSave) return null
            if (token !in saved) {
                saved[token] = kind to pdu
                if (kind == DurableMmsRoute.NORMAL) sharedWrites++
            }
            if (crashAfterSave) { crashAfterSave = false; error("invented restart") }
            return token
        }
        override suspend fun verify(token: String, pdu: FakePdu, saved: String): Boolean = !failVerify && this.saved[token]?.second === pdu
        override suspend fun complete(token: String): Boolean {
            cleanupCalls++
            if (failCleanup) return false
            privatePdu = null
            return true
        }
    }

    @Test fun lockedGroupNeverUsesSharedStore() = runTest {
        val store = Store(DurableMmsRoute.LOCKED)
        assertEquals(DurableMmsResult.SAVED, DurableMmsProcessor(store).process("stable"))
        assertEquals(0, store.sharedWrites)
        assertEquals(1, store.saved.size)
        assertNull(store.privatePdu)
    }

    @Test fun normalUsesSharedStoreOnlyAfterKnownRoute() = runTest {
        val store = Store(DurableMmsRoute.NORMAL)
        assertEquals(DurableMmsResult.SAVED, DurableMmsProcessor(store).process("stable"))
        assertEquals(1, store.sharedWrites)
    }

    @Test fun unknownEncryptionAndStorageFailuresRetainThePrivatePdu() = runTest {
        for (kind in listOf("unknown", "encryption", "storage", "verify", "cleanup")) {
            val store = Store(if (kind == "unknown") DurableMmsRoute.UNKNOWN else DurableMmsRoute.LOCKED)
            store.failSave = kind == "encryption" || kind == "storage"
            store.failVerify = kind == "verify"
            store.failCleanup = kind == "cleanup"
            assertEquals(DurableMmsResult.RETRY, DurableMmsProcessor(store).process("stable"))
            assertNotNull(store.privatePdu)
            assertEquals(0, store.sharedWrites)
            if (kind != "cleanup") assertEquals(0, store.cleanupCalls)
        }
    }

    @Test fun restartAfterCommitDoesNotSaveAgain() = runTest {
        val store = Store(DurableMmsRoute.NORMAL).apply { crashAfterSave = true }
        assertEquals(DurableMmsResult.RETRY, DurableMmsProcessor(store).process("stable"))
        assertNotNull(store.privatePdu)
        assertEquals(DurableMmsResult.SAVED, DurableMmsProcessor(store).process("stable"))
        assertEquals(1, store.saved.size)
        assertEquals(1, store.sharedWrites)
    }
}
