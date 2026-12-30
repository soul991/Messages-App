package com.messages.app.mms

import android.content.Context
import java.security.MessageDigest

/** Opaque, backup-excluded suppression fingerprints for confirmed reset deletions. */
internal class MmsResetTombstones(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE)

    /** At least one stable carrier transaction or full PDU digest must be known. */
    fun record(token: String, transactionId: String?, pduSha256: String?, wapSha256: String? = null): Boolean = synchronized(lock) {
        if (!validToken(token)) return@synchronized false
        val transaction = transactionKey(transactionId)
        val pdu = pduKey(pduSha256)
        val wap = wapKey(wapSha256)
        if (transaction == null && pdu == null && wap == null) return@synchronized false
        val editor = prefs.edit().putBoolean("token_$token", true)
        transaction?.let { editor.putBoolean(it, true) }
        pdu?.let { editor.putBoolean(it, true) }
        wap?.let { editor.putBoolean(it, true) }
        editor.commit()
    }

    fun recordedForToken(token: String): Boolean = synchronized(lock) {
        validToken(token) && prefs.getBoolean("token_$token", false)
    }

    /** The token is transient recovery state; suppression fingerprints remain. */
    fun forgetToken(token: String): Boolean = synchronized(lock) {
        validToken(token) && prefs.edit().remove("token_$token").commit()
    }

    fun blocks(transactionId: String?, pduSha256: String?, wapSha256: String? = null): Boolean = synchronized(lock) {
        val transaction = transactionKey(transactionId)
        val pdu = pduKey(pduSha256)
        val wap = wapKey(wapSha256)
        (transaction != null && prefs.getBoolean(transaction, false)) ||
            (pdu != null && prefs.getBoolean(pdu, false)) ||
            (wap != null && prefs.getBoolean(wap, false))
    }

    /** Preserve the exact carrier notification when its redelivered PDU was suppressed. */
    fun addWapFingerprint(wapSha256: String): Boolean = synchronized(lock) {
        val key = wapKey(wapSha256) ?: return@synchronized false
        prefs.edit().putBoolean(key, true).commit()
    }

    private fun transactionKey(value: String?): String? {
        if (value.isNullOrBlank() || value.length > 1024) return null
        return "transaction_" + digest(value.toByteArray(Charsets.UTF_8))
    }

    private fun pduKey(value: String?): String? =
        value?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let { "pdu_$it" }

    private fun wapKey(value: String?): String? =
        value?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let { "wap_$it" }

    private fun validToken(value: String) = value.matches(Regex("(?:[a-f0-9]{32}|w[a-f0-9]{64})"))

    companion object {
        private val lock = Any()
        fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
