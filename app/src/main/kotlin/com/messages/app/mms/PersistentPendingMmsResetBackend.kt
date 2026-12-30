package com.messages.app.mms

import android.content.Context
import com.messages.core.MessageRepository
import com.messages.core.db.Spaces
import com.messages.core.io.BoundedRead
import com.messages.core.mms.MmsPduParser
import java.io.File

/**
 * Persistent reset mechanics. The caller holds the repository routing lock.
 */
internal class PersistentPendingMmsResetBackend(
    private val context: Context,
    private val classify: suspend (MmsTransactions.Record) -> DurableMmsRoute,
    private val removeRecovery: suspend (String) -> Boolean,
    private val wipe: suspend () -> Boolean,
    private val pduFingerprint: suspend (MmsTransactions.Record) -> String? = { null },
    private val canBegin: suspend () -> Boolean = { true },
) : PendingMmsResetBackend {
    private val journal = PendingMmsResetJournal(context)

    override suspend fun beginOrResume() = canBegin() && MmsTransactions.beginConfirmedReset(context)

    override suspend fun unclassified(): List<String> {
        check(MmsTransactions.includeResetDownloads(context))
        return checkNotNull(journal.read()).dispositions.filterValues { it == PendingMmsResetJournal.PENDING }.keys.sorted()
    }

    override suspend fun route(token: String): DurableMmsRoute {
        if (token.startsWith("w")) {
            val wapToken = token.drop(1)
            val entry = PrivateWapQueue(context).read(wapToken) ?: return DurableMmsRoute.UNKNOWN
            val linked = entry.downloadToken
            entry.pdu.fill(0)
            if (linked == null || !MmsTransactions.linkIncomingNotification(context, wapToken, linked)) return DurableMmsRoute.UNKNOWN
            val record = MmsTransactions.resetDownloadSnapshot(context)?.singleOrNull { it.token == linked }
                ?: return DurableMmsRoute.UNKNOWN
            return classify(record)
        }
        val record = MmsTransactions.resetDownloadSnapshot(context)?.singleOrNull { it.token == token }
            ?: return DurableMmsRoute.UNKNOWN
        return classify(record)
    }

    override suspend fun recordDisposition(token: String, delete: Boolean) = journal.classify(token, delete)
    override suspend fun sealPlan() = MmsTransactions.sealConfirmedReset(context)
    override suspend fun nextDeletion(): String? =
        checkNotNull(journal.read()).dispositions.filterValues { it == PendingMmsResetJournal.DELETE }.keys.sorted().firstOrNull()

    override suspend fun deleteMarked(token: String): Boolean {
        val tombstones = MmsResetTombstones(context)
        if (token.startsWith("w")) {
            val wapToken = token.drop(1)
            if (!tombstones.recordedForToken(token)) {
                val entry = PrivateWapQueue(context).read(wapToken) ?: return false
                val transaction = try { MmsPduParser.parseNotificationInd(entry.pdu)?.transactionId } finally { entry.pdu.fill(0) }
                if (!tombstones.record(token, transaction, null, wapToken)) return false
            }
            if (!MmsTransactions.discardNotificationForConfirmedReset(context, token)) return false
            if (!journal.deleted(token)) return false
            return tombstones.forgetToken(token)
        }
        if (!tombstones.recordedForToken(token)) {
            val record = MmsTransactions.resetDownloadSnapshot(context)?.singleOrNull { it.token == token } ?: return false
            val wap = record.fileName.removePrefix("mms_").removeSuffix(".pdu")
            if (!tombstones.record(token, record.transactionId, pduFingerprint(record), wap.takeIf { record.persistentDownload })) return false
        }
        if (!MmsTransactions.discardForConfirmedReset(context, token)) return false
        if (!removeRecovery(token)) return false
        if (!journal.deleted(token)) return false
        return MmsTransactions.finishResetDiscard(context, token)
    }

    override suspend fun wipeLockedSpace(): Boolean {
        if (checkNotNull(journal.read()).wiped) return true
        if (!MmsTransactions.includeResetDownloads(context) || !MmsTransactions.sealConfirmedReset(context)) return false
        if (checkNotNull(journal.read()).dispositions.values.any { it == PendingMmsResetJournal.DELETE }) return false
        if (!wipe()) return false
        if (!MmsTransactions.includeResetDownloads(context)) return false
        return journal.wiped()
    }

    override suspend fun finish(): Boolean {
        val plan = journal.read() ?: return false
        for ((token, disposition) in plan.dispositions) {
            if (disposition == PendingMmsResetJournal.KEEP && token.startsWith("w") &&
                !MmsTransactions.markNotificationKeptAfterReset(context, token)) return false
            if (disposition == PendingMmsResetJournal.DELETED) {
                val cleaned = if (token.startsWith("w")) MmsResetTombstones(context).forgetToken(token)
                    else MmsTransactions.finishResetDiscard(context, token)
                if (!cleaned) return false
            }
        }
        return MmsTransactions.finishConfirmedReset(context)
    }

    companion object {
        fun forRepository(
            context: Context,
            repository: MessageRepository,
            ownNumbers: suspend () -> List<String>?,
            wipe: suspend () -> Boolean,
        ) = PersistentPendingMmsResetBackend(
            context = context,
            classify = { record ->
                if (record.suppressedSha256 != null) DurableMmsRoute.UNKNOWN else when (val checkpoint = MmsVerificationJournal(repository.db.pendingMms()).read(record.token)) {
                    MmsVerificationJournal.Entry.Invalid -> DurableMmsRoute.UNKNOWN
                    is MmsVerificationJournal.Entry.Verified -> {
                        if (record.cleanupMessageId != null &&
                            (record.cleanupMessageId != checkpoint.row.messageId || record.cleanupSha256 != checkpoint.sha256)) {
                            DurableMmsRoute.UNKNOWN
                        } else verifiedRoute(repository, record, checkpoint.row.messageId!!)
                    }
                    MmsVerificationJournal.Entry.Missing -> record.cleanupMessageId?.let {
                        verifiedRoute(repository, record, it)
                    } ?: pduRoute(context, repository, record, ownNumbers)
                    is MmsVerificationJournal.Entry.Staged -> if (record.cleanupMessageId != null) DurableMmsRoute.UNKNOWN
                        else pduRoute(context, repository, record, ownNumbers)
                }
            },
            removeRecovery = { token ->
                repository.db.pendingMms().delete(token)
                repository.db.pendingMms().byToken(token) == null
            },
            wipe = wipe,
            pduFingerprint = { record ->
                val checkpoint = MmsVerificationJournal(repository.db.pendingMms()).read(record.token)
                when (checkpoint) {
                    is MmsVerificationJournal.Entry.Verified ->
                        if (checkpoint.row.fileName == record.fileName && checkpoint.row.createdAt == record.createdAt &&
                            (record.cleanupMessageId == null || (record.cleanupMessageId == checkpoint.row.messageId && record.cleanupSha256 == checkpoint.sha256))) {
                            checkpoint.sha256
                        } else completePduDigest(context, record)
                    MmsVerificationJournal.Entry.Missing -> record.cleanupSha256 ?: record.suppressedSha256 ?: completePduDigest(context, record)
                    is MmsVerificationJournal.Entry.Staged -> record.suppressedSha256 ?: completePduDigest(context, record)
                    MmsVerificationJournal.Entry.Invalid -> null
                }
            },
            canBegin = {
                val registered = MmsTransactions.resetDownloadSnapshot(context)?.mapTo(mutableSetOf()) { it.token }
                registered != null && repository.db.pendingMms().all().all { it.token in registered }
            },
        )

        private fun completePduDigest(context: Context, record: MmsTransactions.Record): String? {
            val pdu = loadPdu(context, record) ?: return null
            return try {
                val parsed = MmsPduParser.parseRetrieveConfStrict(pdu) ?: return null
                try { MmsResetTombstones.digest(pdu) } finally { parsed.attachments.forEach { it.data.fill(0) } }
            } finally { pdu.fill(0) }
        }

        private suspend fun verifiedRoute(repository: MessageRepository, record: MmsTransactions.Record, messageId: Long): DurableMmsRoute {
            val message = repository.db.messages().byId(messageId)
            val transaction = MmsTransactions.receiveTransactionId(record)
            if (message == null || message.isOutgoing || transaction == null || message.mmsTransactionId != transaction) {
                return DurableMmsRoute.UNKNOWN
            }
            return when (message.space) {
                Spaces.LOCKED -> DurableMmsRoute.LOCKED
                Spaces.NORMAL -> DurableMmsRoute.NORMAL
                else -> DurableMmsRoute.UNKNOWN
            }
        }

        private suspend fun pduRoute(context: Context, repository: MessageRepository, record: MmsTransactions.Record,
            ownNumbers: suspend () -> List<String>?): DurableMmsRoute {
            val pdu = loadPdu(context, record) ?: return DurableMmsRoute.UNKNOWN
            return try {
                when (repository.incomingMmsRoute(pdu, record.address, ownNumbers())) {
                    MessageRepository.IncomingMmsRoute.LOCKED -> DurableMmsRoute.LOCKED
                    MessageRepository.IncomingMmsRoute.NORMAL -> DurableMmsRoute.NORMAL
                    MessageRepository.IncomingMmsRoute.UNKNOWN -> DurableMmsRoute.UNKNOWN
                }
            } finally { pdu.fill(0) }
        }

        /** Compare both copies when present; a mismatch cannot authorize a normal route. */
        internal fun loadPdu(context: Context, record: MmsTransactions.Record): ByteArray? {
            if (!record.downloadReady) return null
            val source = MmsTransactions.pduFile(context, record) ?: return null
            val downloadDirectory = if (record.persistentDownload) MmsTransactions.downloadDir(context) else MmsTransactions.pduDir(context)
            val staged = PrivateMmsFiles(File(context.filesDir, "mms_incoming_staged"), downloadDirectory,
                MmsPduParser.MAX_PDU_BYTES.toLong()).resolve(record.token) ?: return null
            val sourceExists = source.isFile
            val stagedExists = staged.isFile
            if (!sourceExists && !stagedExists) return null
            val primary = BoundedRead.readFile(if (stagedExists) staged else source, MmsPduParser.MAX_PDU_BYTES) ?: return null
            if (!sourceExists || !stagedExists) return primary
            val second = BoundedRead.readFile(source, MmsPduParser.MAX_PDU_BYTES)
            val matches = second != null && primary.contentEquals(second)
            second?.fill(0)
            if (!matches) { primary.fill(0); return null }
            return primary
        }
    }
}
