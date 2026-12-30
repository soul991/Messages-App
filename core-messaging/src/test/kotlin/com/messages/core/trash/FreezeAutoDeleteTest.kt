package com.messages.core.trash

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FreezeAutoDeleteTest {

    private lateinit var context: Context
    private lateinit var repo: MessageRepository

    @Test fun stalePurgeCannotDeleteRestoredOrRetrashedMessages() = runBlocking {
        val dao = repo.db.messages()
        val row = com.messages.core.db.MessageEntity(threadId = 91, address = "DEMO",
            body = "Invented", timestamp = 1L, isOutgoing = false, trashed = true, trashedAt = 2L)
        val id = dao.insert(row)
        val stale = dao.trashExpiredBefore(10L).single { it.id == id }
        TrashRetention.setAutoPurgeEnabled(context, true)
        try {
            dao.update(stale.copy(trashed = false, trashedAt = null))
            assertEquals(false, repo.purgeIfExpired(stale.id, 10L))
            assertEquals(false, dao.byId(id)?.trashed)
            dao.update(stale.copy(trashedAt = 10L))
            assertEquals(false, repo.purgeIfExpired(id, 10L))
            TrashRetention.setAutoPurgeEnabled(context, false)
            assertEquals(false, repo.purgeIfExpired(id, 11L))
            TrashRetention.setAutoPurgeEnabled(context, true)
            assertEquals(true, repo.purgeIfExpired(id, 11L))
            assertEquals(null, dao.byId(id))
        } finally {
            TrashRetention.setAutoPurgeEnabled(context, false)
        }
    }

    @Before
    fun setUp() {
        MessageRepository.resetForTests()
        context = ApplicationProvider.getApplicationContext()
        repo = MessageRepository.get(context)
    }

    @After
    fun tearDown() {
        MessageRepository.resetForTests()
    }

    @Test
    fun `purgeExpiredTrash is frozen and returns zero without deleting`() = runBlocking {
        val deleted = repo.purgeExpiredTrash()
        assertEquals("Frozen purgeExpiredTrash must return 0", 0, deleted)
    }

    @Test
    fun `cleanupExpiredOtps is frozen and returns zero without deleting`() = runBlocking {
        val deleted = repo.cleanupExpiredOtps(0L)
        assertEquals("Frozen cleanupExpiredOtps must return 0", 0, deleted)
    }

    @Test
    fun `cleanupExpiredSpam is frozen and returns zero without deleting`() = runBlocking {
        val deleted = repo.cleanupExpiredSpam(0L)
        assertEquals("Frozen cleanupExpiredSpam must return 0", 0, deleted)
    }

    @Test
    fun `deleteForever serializes with restoreFromTrash and keeps media invariants`() = runBlocking {
        val dao = repo.db.messages()
        val mediaFile = java.io.File(context.cacheDir, "trash-mutex-test-${System.nanoTime()}.bin").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        try {
            repeat(10) { i ->
                val id = dao.insert(
                    com.messages.core.db.MessageEntity(
                        threadId = 92L + i,
                        address = "DEMO$i",
                        body = "Invented race test $i",
                        timestamp = 100L + i,
                        isOutgoing = false,
                        trashed = true,
                        trashedAt = 200L + i,
                        mediaUri = mediaFile.absolutePath,
                    )
                )
                listOf(
                    async(Dispatchers.IO) { repo.deleteForever(id) },
                    async(Dispatchers.IO) { repo.restoreFromTrash(id) },
                ).awaitAll()
                val after = dao.byId(id)
                if (after != null) {
                    assertEquals("If row survived race, it must be cleanly restored", false, after.trashed)
                    assertEquals(null, after.trashedAt)
                    org.junit.Assert.assertTrue("Surviving row media must still exist", mediaFile.exists())
                    repo.deleteForever(id)
                }
            }
            // Also verify deleteForever unlinks unreferenced file once all rows are gone.
            org.junit.Assert.assertFalse("Unreferenced media must be deleted after deleteForever", mediaFile.exists())
        } finally {
            mediaFile.delete()
        }
    }

    @Test
    fun `deleteForever blocks on shared trashMutation mutex until holder completes`() = runBlocking {
        val dao = repo.db.messages()
        val id = dao.insert(
            com.messages.core.db.MessageEntity(
                threadId = 199,
                address = "DEMO-MUTEX",
                body = "Invented mutex check",
                timestamp = 10L,
                isOutgoing = false,
                trashed = true,
                trashedAt = 20L,
            )
        )
        val field = MessageRepository::class.java.getDeclaredField("trashMutation").apply { isAccessible = true }
        val mutex = field.get(repo) as kotlinx.coroutines.sync.Mutex
        mutex.lock()
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val job = async(Dispatchers.IO) {
            started.complete(Unit)
            repo.deleteForever(id)
        }
        started.await()
        kotlinx.coroutines.delay(50)
        assertEquals("deleteForever must wait on trashMutation", false, job.isCompleted)
        org.junit.Assert.assertNotNull("Row must remain until mutex is released", dao.byId(id))
        mutex.unlock()
        job.await()
        assertEquals("Row must be deleted once mutex is released", null, dao.byId(id))
    }
}
