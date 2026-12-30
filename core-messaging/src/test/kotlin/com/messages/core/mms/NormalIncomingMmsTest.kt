package com.messages.core.mms

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import com.messages.core.db.ConversationEntity
import com.messages.core.db.MessageEntity
import com.messages.core.db.Spaces
import com.messages.core.secret.TestKeyBox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NormalIncomingMmsTest {
    private lateinit var context: Context
    private lateinit var repo: MessageRepository
    private lateinit var provider: RetryProbeProvider
    private val sender = "+15550001111"
    private val tx = "invented-tx"

    @Before fun setUp() {
        MessageRepository.resetForTests()
        context = ApplicationProvider.getApplicationContext()
        provider = Robolectric.buildContentProvider(RetryProbeProvider::class.java).create("mms").get()
        repo = MessageRepository.get(context)
    }

    @After fun tearDown() {
        repo.failNormalAfterProviderForTests = false
        repo.failNormalAttachmentForTests = false
        repo.normalPartReaderForTests = null
        repo.onPrivateMmsRoutingLockForTests = null
        repo.onLockedRouteMutationForTests = null
        MessageRepository.resetForTests()
    }

    private fun pdu() = MmsPduBuilder.buildSendReq(listOf(sender),
        listOf(MmsPduBuilder.Part("text/plain", null, "invented body".toByteArray())), tx)
        .also { it[1] = 0x84.toByte() }

    @Test fun privateDispatcherSavesNormalPduAndRecognizesRetry() = runTest {
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, space = Spaces.NORMAL))
        val saved = repo.savePrivateIncomingMms(pdu(), sender, null, 1000, tx, subId = 2)
        assertTrue(saved is MessageRepository.PrivateIncomingMmsResult.Saved)
        assertEquals(2, (saved as MessageRepository.PrivateIncomingMmsResult.Saved).message.subId)
        assertEquals(2, requireNotNull(repo.db.messages().byMmsTransactionId(tx)).subId)
        assertEquals(1, provider.ids.size)
        assertEquals(MessageRepository.PrivateIncomingMmsResult.AlreadySaved,
            repo.savePrivateIncomingMms(pdu(), sender, null, 1000, tx, subId = 2))
        assertEquals(1, provider.ids.size)
    }

    @Test fun privateDispatcherPreservesSubIdForLockedIncomingMms() = runTest {
        TestKeyBox.install()
        try {
            repo.db.conversations().upsert(ConversationEntity(threadId = 8L, address = sender, space = Spaces.LOCKED))
            val saved = repo.savePrivateIncomingMms(pdu(), sender, null, 2000, "locked-sub-tx", subId = 3)
            assertTrue(saved is MessageRepository.PrivateIncomingMmsResult.Saved)
            assertEquals(3, (saved as MessageRepository.PrivateIncomingMmsResult.Saved).message.subId)
            val stored = requireNotNull(repo.db.messages().byMmsTransactionId("locked-sub-tx"))
            assertEquals(Spaces.LOCKED, stored.space)
            assertEquals(3, stored.subId)
            assertNull(stored.mmsId)
            assertEquals(0, provider.ids.size)
        } finally {
            TestKeyBox.uninstall()
        }
    }

    @Test fun privateReceiveAndLockedRouteCreationAreSerialized() = runBlocking {
        TestKeyBox.install()
        val receiveEntered = CompletableDeferred<Unit>()
        val releaseReceive = CompletableDeferred<Unit>()
        val mutationStarted = CompletableDeferred<Unit>()
        val mutationEntered = CompletableDeferred<Unit>()
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, space = Spaces.NORMAL))
        repo.onPrivateMmsRoutingLockForTests = { receiveEntered.complete(Unit); releaseReceive.await() }
        repo.onLockedRouteMutationForTests = { mutationEntered.complete(Unit) }
        val receive = async(Dispatchers.Default) { repo.savePrivateIncomingMms(pdu(), sender, null, 1000, tx) }
        var mutation: kotlinx.coroutines.Deferred<Unit>? = null
        try {
            withTimeout(5000) { receiveEntered.await() }
            val routeMutation = async(Dispatchers.Default) {
                mutationStarted.complete(Unit)
                repo.createLockedConversation(7L)
                Unit
            }
            mutation = routeMutation
            withTimeout(5000) { mutationStarted.await() }
            assertNull(withTimeoutOrNull(250) { mutationEntered.await(); true })
            releaseReceive.complete(Unit)
            assertTrue(withTimeout(5000) { receive.await() } is MessageRepository.PrivateIncomingMmsResult.Saved)
            withTimeout(5000) { routeMutation.await() }
            assertTrue(mutationEntered.isCompleted)
            assertEquals(MessageRepository.IncomingMmsRoute.LOCKED, repo.incomingMmsRoute(sender))
        } finally {
            releaseReceive.complete(Unit)
            receive.cancel()
            mutation?.cancel()
            repo.onPrivateMmsRoutingLockForTests = null
            repo.onLockedRouteMutationForTests = null
            TestKeyBox.uninstall()
        }
    }

    @Test fun privateReceiveSerializesWithMoveAndLockedWipe() = runBlocking {
        TestKeyBox.install()
        try {
            for (operation in listOf("move", "wipe")) {
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val mutationStarted = CompletableDeferred<Unit>()
                repo.onPrivateMmsRoutingLockForTests = { entered.complete(Unit); release.await() }
                val receive = async(Dispatchers.Default) {
                    repo.savePrivateIncomingMms(byteArrayOf(1, 2), sender, null, 1000, tx)
                }
                var mutation: kotlinx.coroutines.Deferred<Unit>? = null
                try {
                    withTimeout(5000) { entered.await() }
                    val pending = async(Dispatchers.Default) {
                        mutationStarted.complete(Unit)
                        if (operation == "move") repo.moveThreadToSpace(9988L, Spaces.NORMAL, Spaces.LOCKED)
                        else repo.wipeLockedSpace()
                        Unit
                    }
                    mutation = pending
                    withTimeout(5000) { mutationStarted.await() }
                    assertNull(withTimeoutOrNull(250) { pending.await(); true })
                    release.complete(Unit)
                    assertEquals(MessageRepository.PrivateIncomingMmsResult.Retry, withTimeout(5000) { receive.await() })
                    withTimeout(5000) { pending.await() }
                } finally {
                    release.complete(Unit)
                    receive.cancel()
                    mutation?.cancel()
                    repo.onPrivateMmsRoutingLockForTests = null
                }
            }
        } finally { TestKeyBox.uninstall() }
    }

    @Test fun cancellingPrivateReceiveReleasesTheRoutingLock() = runBlocking {
        TestKeyBox.install()
        val entered = CompletableDeferred<Unit>()
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, space = Spaces.NORMAL))
        repo.onPrivateMmsRoutingLockForTests = { entered.complete(Unit); awaitCancellation() }
        val receive = async(Dispatchers.Default) { repo.savePrivateIncomingMms(pdu(), sender, null, 1000, tx) }
        try {
            withTimeout(5000) { entered.await() }
            receive.cancelAndJoin()
            withTimeout(5000) { repo.createLockedConversation(7L) }
            assertEquals(MessageRepository.IncomingMmsRoute.LOCKED, repo.incomingMmsRoute(sender))
        } finally {
            receive.cancel()
            repo.onPrivateMmsRoutingLockForTests = null
            TestKeyBox.uninstall()
        }
    }

    @Test fun restartAfterProviderSaveAdoptsTheSameRowWithoutDuplicate() = runTest {
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, space = Spaces.NORMAL))
        repo.failNormalAfterProviderForTests = true
        assertTrue(runCatching { repo.saveNormalIncomingMms(pdu(), sender, null, 1000, tx) }.isFailure)
        assertEquals(1, provider.ids.size)
        assertNull(repo.db.messages().byMmsTransactionId(tx))
        repo.failNormalAfterProviderForTests = false
        MessageRepository.resetForTests()
        repo = MessageRepository.get(context)
        val saved = repo.saveNormalIncomingMms(pdu(), sender, null, 1000, tx)
        assertTrue(saved is MessageRepository.NormalMmsResult.Saved)
        assertEquals(1, provider.ids.size)
        assertEquals(MessageRepository.NormalMmsResult.AlreadySaved,
            repo.saveNormalIncomingMms(pdu(), sender, null, 1000, tx))
        assertEquals(1, repo.db.messages().allInSpace(Spaces.NORMAL).count { it.mmsTransactionId == tx })
    }

    @Test fun partialProviderRowRemainsUntouchedAndIsNotDuplicated() = runTest {
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, space = Spaces.NORMAL))
        provider.ids += 42
        assertEquals(MessageRepository.NormalMmsResult.Retry,
            repo.saveNormalIncomingMms(pdu(), sender, null, 1000, tx))
        assertEquals(listOf(42L), provider.ids)
        assertEquals(0, provider.writes)
        assertNull(repo.db.messages().byMmsTransactionId(tx))
    }

    @Test fun lockedAndUnknownRoutesDoNotAccessProviderForWriting() = runTest {
        repo.db.conversations().upsert(ConversationEntity(threadId = -7L, address = sender, space = Spaces.LOCKED))
        assertEquals(MessageRepository.NormalMmsResult.NotNormal,
            repo.saveNormalIncomingMms(pdu(), sender, null, 1000, tx))
        assertEquals(MessageRepository.NormalMmsResult.Retry,
            repo.saveNormalIncomingMms(byteArrayOf(1, 2), sender, null, 1000, tx))
        assertEquals(0, provider.writes)
        assertTrue(provider.ids.isEmpty())
    }

    @Test fun interruptedMoveCannotRouteTheThreadThroughNormalProvider() = runTest {
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, space = Spaces.NORMAL))
        repo.db.messages().insert(MessageEntity(threadId = 7L, address = sender, body = "", timestamp = 1,
            isOutgoing = false, space = Spaces.LOCKED))
        assertEquals(MessageRepository.IncomingMmsRoute.LOCKED, repo.incomingMmsRoute(sender))
        assertEquals(MessageRepository.NormalMmsResult.NotNormal,
            repo.saveNormalIncomingMms(pdu(), sender, null, 1000, tx))
        assertEquals(MessageRepository.ProtectedMmsResult.Unknown,
            repo.saveProtectedIncomingMms(sender, sender, "invented body", 1000, tx, emptyList(), pdu()))
        assertEquals(0, provider.writes)
    }

    @Test fun missingConversationForLockedRowsMakesRoutingUnknown() = runTest {
        repo.db.messages().insert(MessageEntity(threadId = -55L, address = sender, body = "", timestamp = 1,
            isOutgoing = false, space = Spaces.LOCKED))
        assertEquals(MessageRepository.IncomingMmsRoute.UNKNOWN, repo.incomingMmsRoute("+15550009999"))
        assertEquals(MessageRepository.NormalMmsResult.NotNormal,
            repo.saveNormalIncomingMms(pdu(), sender, null, 1000, tx))
        assertEquals(0, provider.writes)
    }

    @Test fun legacyLockedConversationBlocksNormalReceive() = runTest {
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, locked = true, space = Spaces.NORMAL))
        assertEquals(MessageRepository.IncomingMmsRoute.LOCKED, repo.incomingMmsRoute(sender))
        assertEquals(MessageRepository.NormalMmsResult.NotNormal,
            repo.saveNormalIncomingMms(pdu(), sender, null, 1000, tx))
        assertEquals(0, provider.writes)
    }

    @Test fun attachmentStorageFailureKeepsProviderRowForSafeRetry() = runTest {
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, space = Spaces.NORMAL))
        val raw = MmsPduBuilder.buildSendReq(listOf(sender), listOf(
            MmsPduBuilder.Part("text/plain", null, "invented body".toByteArray()),
            MmsPduBuilder.Part("audio/mp4", "clip.m4a", byteArrayOf(1, 2, 3)),
        ), tx).also { it[1] = 0x84.toByte() }
        provider.ids += 42
        provider.parts += RetryProbeProvider.Part(1, "text/plain", null, "invented body", null)
        provider.parts += RetryProbeProvider.Part(2, "audio/mp4", "clip.m4a", null, byteArrayOf(1, 2, 3))
        repo.normalPartReaderForTests = { uri, limit ->
            provider.parts.firstOrNull { it.id == uri.lastPathSegment?.toLongOrNull() }?.bytes
                ?.takeIf { it.size <= limit }?.clone()
        }
        repo.failNormalAttachmentForTests = true
        assertTrue(runCatching { repo.saveNormalIncomingMms(raw, sender, null, 1000, tx) }.isFailure)
        assertNull(repo.db.messages().byMmsTransactionId(tx))
        assertEquals(listOf(42L), provider.ids)
        repo.failNormalAttachmentForTests = false
        val saved = repo.saveNormalIncomingMms(raw, sender, null, 1000, tx) as MessageRepository.NormalMmsResult.Saved
        val file = java.io.File(requireNotNull(saved.message.mediaUri))
        try {
            assertArrayEquals(byteArrayOf(1, 2, 3), file.readBytes())
            assertEquals(MessageRepository.NormalMmsResult.AlreadySaved,
                repo.saveNormalIncomingMms(raw, sender, null, 1000, tx))
            assertEquals(1, provider.ids.size)
        } finally { file.delete() }
    }

    @Test fun failedPostCommitVerificationKeepsSavedRowForRetry() = runTest {
        repo.db.conversations().upsert(ConversationEntity(threadId = 7L, address = sender, space = Spaces.NORMAL))
        val raw = MmsPduBuilder.buildSendReq(listOf(sender), listOf(
            MmsPduBuilder.Part("text/plain", null, "invented body".toByteArray()),
            MmsPduBuilder.Part("audio/mp4", "clip.m4a", byteArrayOf(1, 2, 3)),
        ), tx).also { it[1] = 0x84.toByte() }
        val original = raw.clone()
        provider.ids += 42
        provider.parts += RetryProbeProvider.Part(1, "text/plain", null, "invented body", null)
        provider.parts += RetryProbeProvider.Part(2, "audio/mp4", "clip.m4a", null, byteArrayOf(1, 2, 3))
        var reads = 0
        repo.normalPartReaderForTests = { _, _ ->
            reads++
            if (reads == 3) null else byteArrayOf(1, 2, 3)
        }
        assertTrue(runCatching { repo.saveNormalIncomingMms(raw, sender, null, 1000, tx) }.isFailure)
        assertArrayEquals(original, raw)
        val saved = requireNotNull(repo.db.messages().byMmsTransactionId(tx))
        val file = java.io.File(requireNotNull(saved.mediaUri))
        try {
            assertTrue(file.exists())
            repo.normalPartReaderForTests = { _, _ -> byteArrayOf(1, 2, 3) }
            assertEquals(MessageRepository.NormalMmsResult.AlreadySaved,
                repo.saveNormalIncomingMms(raw, sender, null, 1000, tx))
            assertEquals(1, provider.ids.size)
        } finally { file.delete() }
    }
}
