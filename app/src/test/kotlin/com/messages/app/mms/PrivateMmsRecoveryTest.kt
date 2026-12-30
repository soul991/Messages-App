package com.messages.app.mms

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import com.messages.core.db.PendingMmsEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateMmsRecoveryTest {
    private lateinit var context: Context
    private lateinit var repository: MessageRepository
    private val files = mutableListOf<File>()
    private val queueTokens = mutableListOf<String>()

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repository = MessageRepository.get(context)
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
    }

    @After fun tearDown() = runTest {
        queueTokens.forEach { repository.db.pendingMms().delete(it) }
        files.forEach { it.delete() }
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
    }

    private fun register(name: String): String {
        val file = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "mms_recovery_$name.pdu")
            .apply { writeBytes(byteArrayOf(1, 2, 3)); files += this }
        return MmsTransactions.register(context, file.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"))
    }

    @Test fun readyAndOrphanedQueueEntriesAreRecoveredButResetDefersThem() = runTest {
        val ready = register("ready")
        val unready = register("unready")
        assertNotNull(MmsTransactions.claimDownloaded(context, ready))
        MmsTransactions.releaseDownload(ready)
        val orphan = "a".repeat(32).also(queueTokens::add)
        repository.db.pendingMms().insert(PendingMmsEntity(orphan, "mms_orphan.pdu", 1, "STAGED"))
        val candidates = requireNotNull(PrivateMmsRecovery.candidates(context, repository))
        assertEquals(setOf(ready, orphan), candidates.toSet())
        assertFalse(unready in candidates)
        val backend = PersistentPendingMmsResetBackend.forRepository(context, repository, ownNumbers = { null }, wipe = { true })
        assertFalse(backend.beginOrResume()) // An orphaned queue entry cannot be silently omitted from reset.
        repository.db.pendingMms().delete(orphan)
        assertTrue(backend.beginOrResume())
        assertTrue(requireNotNull(PrivateMmsRecovery.candidates(context, repository)).isEmpty())
    }

    @Test fun corruptMetadataIsNotSilentlySkipped() = runTest {
        val malformed = "not-a-token".also(queueTokens::add)
        repository.db.pendingMms().insert(PendingMmsEntity(malformed, "mms_orphan.pdu", 1, "STAGED"))
        assertNull(PrivateMmsRecovery.candidates(context, repository))
    }
}
