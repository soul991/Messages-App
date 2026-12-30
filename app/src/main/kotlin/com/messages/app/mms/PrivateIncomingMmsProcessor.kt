package com.messages.app.mms

import android.content.Context
import com.messages.core.MessageRepository
import com.messages.core.io.BoundedRead
import com.messages.core.mms.MmsPduParser
import kotlinx.coroutines.CancellationException
import java.io.File

internal class PrivateIncomingMmsProcessor(
    private val context: Context,
    private val journal: MmsVerificationJournal,
    /** A positive ID means that the message and its complete data were saved and verified. */
    private val saveVerified: suspend (ByteArray, MmsTransactions.Record, String) -> Long?,
    private val checkpointForTests: suspend (Step) -> Unit = {},
    private val suppressionCheckpointForTests: suspend (SuppressionStep) -> Unit = {},
) {
    enum class Step { VERIFIED, NOTIFICATIONS_REMOVED, FILES_REMOVED, CHECKPOINT_REMOVED, AUTHORITY_REMOVED }
    enum class SuppressionStep { MARKED, NOTIFICATIONS_REMOVED, FILES_REMOVED, CHECKPOINT_REMOVED, AUTHORITY_REMOVED }
    enum class Result { COMPLETE, RETRY, DEFERRED }

    suspend fun process(token: String): Result {
        when (MmsTransactions.inspectDownload(context, token)) {
            MmsTransactions.DownloadState.Deferred -> return Result.DEFERRED
            MmsTransactions.DownloadState.Unready, MmsTransactions.DownloadState.Invalid -> return Result.RETRY
            MmsTransactions.DownloadState.Missing -> return finishAfterAuthorityRemoval(token)
            is MmsTransactions.DownloadState.Ready -> Unit
        }
        val claim = MmsTransactions.claimForProcessing(context, token)
        val record = when (claim) {
            is MmsTransactions.DownloadClaim.Claimed -> claim.record
            MmsTransactions.DownloadClaim.Deferred -> return Result.DEFERRED
            MmsTransactions.DownloadClaim.Busy, MmsTransactions.DownloadClaim.Unknown -> return Result.RETRY
        }
        var pdu: ByteArray? = null
        try {
            val uri = MmsTransactions.contentUriOf(context, record) ?: return Result.RETRY
            if (!TelephonyGrants.revokeChecked(context, uri)) return Result.RETRY
            val source = MmsTransactions.pduFile(context, record) ?: return Result.RETRY
            val downloadDir = if (record.persistentDownload) MmsTransactions.downloadDir(context) else MmsTransactions.pduDir(context)
            val files = PrivateMmsFiles(File(context.filesDir, "mms_incoming_staged"), downloadDir, MmsPduParser.MAX_PDU_BYTES.toLong())
            var entry = journal.read(token)
            if (entry is MmsVerificationJournal.Entry.Invalid) return Result.RETRY
            record.suppressedSha256?.let { return finishSuppressed(token, record, source, files, it) }
            val cleanupId = record.cleanupMessageId
            if (cleanupId != null) {
                val cleanupHash = record.cleanupSha256 ?: return Result.RETRY
                if (entry is MmsVerificationJournal.Entry.Verified &&
                    (entry.row.messageId != cleanupId || entry.sha256 != cleanupHash ||
                        entry.row.fileName != record.fileName || entry.row.createdAt != record.createdAt)) return Result.RETRY
                if (entry !is MmsVerificationJournal.Entry.Verified && entry != MmsVerificationJournal.Entry.Missing) return Result.RETRY
                if (!MmsTransactions.cleanupLinkedNotifications(context, token)) return Result.RETRY
                checkpointForTests(Step.NOTIFICATIONS_REMOVED)
                if (!files.deleteAfterRecordedVerification(token, source, cleanupHash)) return Result.RETRY
                if (entry is MmsVerificationJournal.Entry.Verified && !journal.finish(token, cleanupId, cleanupHash)) return Result.RETRY
                checkpointForTests(Step.CHECKPOINT_REMOVED)
                if (!MmsTransactions.finishRecordedCleanup(context, token, cleanupId, cleanupHash)) return Result.RETRY
                checkpointForTests(Step.AUTHORITY_REMOVED)
                return Result.COMPLETE
            }
            if (entry !is MmsVerificationJournal.Entry.Verified) {
                val staged = if (source.isFile) files.stage(token, source) else files.resolve(token)?.takeIf { it.isFile }
                if (staged == null || !journal.stage(token, record.fileName, record.createdAt)) return Result.RETRY
                pdu = BoundedRead.readFile(staged, MmsPduParser.MAX_PDU_BYTES) ?: return Result.RETRY
                val pduHash = MmsResetTombstones.digest(pdu)
                val tombstones = MmsResetTombstones(context)
                if (tombstones.blocks(null, pduHash)) {
                    if (!MmsTransactions.markSuppressedDownload(context, token, pduHash)) return Result.RETRY
                    suppressionCheckpointForTests(SuppressionStep.MARKED)
                    return finishSuppressed(token, record, source, files, pduHash)
                }
                // A transaction-only match may be a reused carrier ID. Hold it
                // privately until its identity can be resolved; do not discard.
                if (tombstones.blocks(record.transactionId, null)) return Result.RETRY
                if (!MmsTransactions.linkedNotificationsSafeToProcess(context, token)) return Result.RETRY
                val transaction = MmsTransactions.resolveReceiveTransaction(context, record, pdu) ?: return Result.RETRY
                val id = saveVerified(pdu, record, transaction) ?: return Result.RETRY
                if (!journal.markVerified(token, id, pdu)) return Result.RETRY
                entry = journal.read(token)
                checkpointForTests(Step.VERIFIED)
            }
            val verified = entry as? MmsVerificationJournal.Entry.Verified ?: return Result.RETRY
            if (verified.row.fileName != record.fileName || verified.row.createdAt != record.createdAt) return Result.RETRY
            if (!MmsTransactions.cleanupLinkedNotifications(context, token)) return Result.RETRY
            checkpointForTests(Step.NOTIFICATIONS_REMOVED)
            if (!files.deleteAfterRecordedVerification(token, source, verified.sha256)) return Result.RETRY
            checkpointForTests(Step.FILES_REMOVED)
            val messageId = verified.row.messageId!!
            if (!MmsTransactions.markVerifiedFilesRemoved(context, token, messageId, verified.sha256)) return Result.RETRY
            if (!journal.finish(token, messageId, verified.sha256)) return Result.RETRY
            checkpointForTests(Step.CHECKPOINT_REMOVED)
            if (!MmsTransactions.finishRecordedCleanup(context, token, messageId, verified.sha256)) return Result.RETRY
            checkpointForTests(Step.AUTHORITY_REMOVED)
            return Result.COMPLETE
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return Result.RETRY
        } finally {
            pdu?.fill(0)
            MmsTransactions.releaseDownload(token)
        }
    }

    private suspend fun finishSuppressed(token: String, record: MmsTransactions.Record, source: File,
        files: PrivateMmsFiles, sha256: String): Result {
        if (!MmsResetTombstones(context).blocks(null, sha256)) return Result.RETRY
        when (val entry = journal.read(token)) {
            is MmsVerificationJournal.Entry.Staged ->
                if (entry.row.fileName != record.fileName || entry.row.createdAt != record.createdAt) return Result.RETRY
            MmsVerificationJournal.Entry.Missing -> Unit
            else -> return Result.RETRY
        }
        if (!MmsTransactions.cleanupLinkedNotifications(context, token, sha256)) return Result.RETRY
        suppressionCheckpointForTests(SuppressionStep.NOTIFICATIONS_REMOVED)
        if (!files.deleteSuppressedRedelivery(token, source, sha256)) return Result.RETRY
        suppressionCheckpointForTests(SuppressionStep.FILES_REMOVED)
        if (!journal.finishSuppressed(token)) return Result.RETRY
        suppressionCheckpointForTests(SuppressionStep.CHECKPOINT_REMOVED)
        if (!MmsTransactions.finishSuppressedDownload(context, token, sha256)) return Result.RETRY
        suppressionCheckpointForTests(SuppressionStep.AUTHORITY_REMOVED)
        return Result.COMPLETE
    }

    /** Authority is removed only after both files; finish a crash-interrupted last step. */
    private suspend fun finishAfterAuthorityRemoval(token: String): Result {
        return try {
            if (PendingMmsResetJournal(context).read() != null) return Result.DEFERRED
            val checkpoint = journal.read(token)
            if (checkpoint == MmsVerificationJournal.Entry.Missing) return Result.COMPLETE
            val entry = checkpoint as? MmsVerificationJournal.Entry.Verified ?: return Result.RETRY
            val fileName = entry.row.fileName
            val roots = listOf(MmsTransactions.pduDir(context), MmsTransactions.downloadDir(context))
            if (roots.any { root ->
                val candidate = File(root, fileName)
                !MmsTransactions.isContained(root, candidate) || candidate.exists()
            }) return Result.RETRY
            val staged = PrivateMmsFiles(File(context.filesDir, "mms_incoming_staged"), roots.first(),
                MmsPduParser.MAX_PDU_BYTES.toLong()).resolve(token) ?: return Result.RETRY
            if (staged.exists()) return Result.RETRY
            if (journal.finish(token, entry.row.messageId!!, entry.sha256)) Result.COMPLETE else Result.RETRY
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.RETRY
        }
    }

    companion object {
        fun forRepository(context: Context, repository: MessageRepository,
            onNew: suspend (MessageRepository.PrivateIncomingMmsResult.Saved) -> Unit = {},
            ownNumbers: suspend () -> List<String>?) =
            PrivateIncomingMmsProcessor(context, MmsVerificationJournal(repository.db.pendingMms()),
                saveVerified = { pdu, record, transaction ->
                    when (val saved = repository.savePrivateIncomingMms(pdu, record.address, ownNumbers(), record.createdAt, transaction, onNew, subId = record.subId)) {
                        is MessageRepository.PrivateIncomingMmsResult.Saved -> saved.message.id
                        MessageRepository.PrivateIncomingMmsResult.AlreadySaved -> repository.db.messages().byMmsTransactionId(transaction)?.id
                        MessageRepository.PrivateIncomingMmsResult.Retry -> null
                    }
                })
    }
}
