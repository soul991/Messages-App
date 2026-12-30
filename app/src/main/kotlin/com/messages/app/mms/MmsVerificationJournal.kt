package com.messages.app.mms

import com.messages.core.db.PendingMmsDao
import com.messages.core.db.PendingMmsEntity
import com.messages.core.mms.MmsPduParser
import java.security.MessageDigest

/** Recovery metadata only. A caller may mark verified only after save and read-back succeed. */
internal class MmsVerificationJournal(private val dao: PendingMmsDao) {
    sealed interface Entry {
        data object Missing : Entry
        data object Invalid : Entry
        data class Staged(val row: PendingMmsEntity) : Entry
        data class Verified(val row: PendingMmsEntity, val sha256: String) : Entry
    }

    suspend fun stage(token: String, fileName: String, createdAt: Long): Boolean {
        if (!validToken(token) || !MmsTransactions.isSafeName(fileName) || createdAt < 0) return false
        dao.insert(PendingMmsEntity(token, fileName, createdAt, STAGED))
        val row = dao.byToken(token) ?: return false
        return row.fileName == fileName && row.createdAt == createdAt && when (entry(row)) {
            is Entry.Staged, is Entry.Verified -> true
            else -> false
        }
    }

    suspend fun read(token: String): Entry {
        if (!validToken(token)) return Entry.Invalid
        return dao.byToken(token)?.let(::entry) ?: Entry.Missing
    }

    /** PDU bytes are caller-owned; they are never stored in this journal. */
    suspend fun markVerified(token: String, messageId: Long, pdu: ByteArray): Boolean {
        if (!validToken(token) || messageId <= 0 || pdu.isEmpty() || pdu.size > MmsPduParser.MAX_PDU_BYTES) return false
        val hash = MessageDigest.getInstance("SHA-256").digest(pdu).joinToString("") { "%02x".format(it) }
        val state = VERIFIED_PREFIX + hash
        val current = read(token)
        if (current is Entry.Verified) return current.row.messageId == messageId && current.sha256 == hash
        if (current !is Entry.Staged) return false
        if (dao.markVerified(token, state, messageId) != 1) return false
        val saved = read(token)
        return saved is Entry.Verified && saved.row.messageId == messageId && saved.sha256 == hash
    }

    /** Call after both PDU copies have been removed or confirmed absent. */
    suspend fun finish(token: String, messageId: Long, sha256: String): Boolean {
        if (!validToken(token) || messageId <= 0 || !validHash(sha256)) return false
        return dao.deleteVerified(token, VERIFIED_PREFIX + sha256, messageId) == 1
    }

    /** Only for a confirmed-reset redelivery after both private copies are gone. */
    suspend fun finishSuppressed(token: String): Boolean = when (read(token)) {
        Entry.Missing -> true
        is Entry.Staged -> dao.deleteStaged(token) == 1
        else -> false
    }

    private fun entry(row: PendingMmsEntity): Entry {
        if (!validToken(row.token) || !MmsTransactions.isSafeName(row.fileName) || row.createdAt < 0) return Entry.Invalid
        if (row.state == STAGED && row.messageId == null) return Entry.Staged(row)
        val messageId = row.messageId
        if (row.state.startsWith(VERIFIED_PREFIX) && messageId != null && messageId > 0) {
            val hash = row.state.removePrefix(VERIFIED_PREFIX)
            if (validHash(hash)) return Entry.Verified(row, hash)
        }
        return Entry.Invalid
    }

    private fun validToken(token: String) = token.matches(Regex("[a-f0-9]{32}"))
    private fun validHash(hash: String) = hash.matches(Regex("[a-f0-9]{64}"))

    companion object {
        private const val STAGED = "STAGED"
        private const val VERIFIED_PREFIX = "VERIFIED:"
    }
}
