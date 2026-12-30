package com.messages.app.mms

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

/**
 * Issue #15: operation authority for the MMS send/download handoff.
 *
 * The platform requires the result `PendingIntent` for
 * `sendMultimediaMessage` / `downloadMultimediaMessage` to be MUTABLE — it
 * appends `EXTRA_MMS_HTTP_STATUS` to the result. The callback extras used to
 * carry the things the receivers then acted on: an absolute `filePath` that
 * gets **deleted** and a `contentUri` whose grants get **revoked**. Even though
 * `Intent.fillIn` cannot overwrite extras already present in the base intent,
 * a callback payload is the wrong place to keep operation authority — a
 * receiver should not be able to be told which file to delete.
 *
 * So the token in the intent is now nothing but an opaque, unguessable id. The
 * authoritative record lives here, on our side:
 *
 * - **Send callbacks are one-shot.** Download callbacks instead retain their
 *   durable record until the received message has been verified.
 * - **Structurally contained.** Only the *file name* is stored, never a path.
 *   The directory is recomputed from `context.cacheDir` at read time and
 *   [pduFile] still canonicalises and verifies containment, so a tampered
 *   record cannot escape `cache/mms`.
 * - **Authority-checked.** [contentUriOf] only ever returns one of our own
 *   FileProvider URIs, so a revoke can't be pointed at something else.
 * - **Time-bounded.** [pruneExpired] settles transactions the platform never
 *   reported back on: the PDU is deleted and the telephony grants revoked
 *   rather than left outstanding indefinitely (also issue #14).
 *
 * Records are persisted with `commit()` because the callback routinely arrives
 * after our process has been killed and restarted.
 */
object MmsTransactions {

    /** The only extra the result callbacks carry. */
    const val EXTRA_TOKEN = "mmsToken"

    private const val PREFS = "mms_transactions"
    private const val PDU_DIR = "mms"

    /**
     * A transaction the platform never settled is abandoned after this long.
     * Generous: a queued MMS can legitimately wait for connectivity. The point
     * is that "never" is not an option, not that this is a deadline.
     */
    private const val MAX_AGE_MS = 6L * 60 * 60 * 1000

    private val random = SecureRandom()
    private val claimedDownloads = mutableSetOf<String>()

    /** The authoritative side of one in-flight MMS transaction. */
    data class Record(
        val token: String,
        /** Stored message row for the send path; `-1` on the download path. */
        val messageId: Long,
        /** Name only — resolved against [pduDir] at read time, never a path. */
        val fileName: String,
        val contentUri: String,
        /** Display fallback for the download path; never used as authority. */
        val address: String?,
        val transactionId: String?,
        val createdAt: Long,
        val downloadReady: Boolean = false,
        val persistentDownload: Boolean = false,
        val downloadStarted: Boolean = false,
        val cleanupMessageId: Long? = null,
        val cleanupSha256: String? = null,
        val suppressedSha256: String? = null,
        val resolvedTransactionId: String? = null,
        val subId: Int? = null,
    )

    /** Stable fallback identity for carriers that omit a transaction ID. */
    internal fun receiveTransactionId(record: Record): String? {
        if (record.messageId != -1L || !record.token.matches(Regex("[a-f0-9]{32}"))) return null
        return record.transactionId?.takeIf { it.isNotBlank() } ?: record.resolvedTransactionId
    }

    /** Resolve missing carrier IDs from the exact PDU, durably before any save. */
    @Synchronized
    internal fun resolveReceiveTransaction(context: Context, record: Record, pdu: ByteArray): String? {
        if (record.token !in claimedDownloads || pdu.isEmpty() || pdu.size > com.messages.core.mms.MmsPduParser.MAX_PDU_BYTES) return null
        val prefs = prefs(context)
        val raw = prefs.getString(record.token, null) ?: return null
        val current = parse(record.token, raw) ?: return null
        if (current.messageId != -1L || !current.downloadReady || resetBlocksDownload(context, raw)) return null
        current.transactionId?.takeIf { it.isNotBlank() }?.let { return it }
        val resolved = "V4PDU-" + MmsResetTombstones.digest(pdu)
        if (current.resolvedTransactionId != null) return resolved.takeIf { it == current.resolvedTransactionId }
        return if (prefs.edit().putString(record.token, JSONObject(raw).put("resolvedTransactionId", resolved).toString()).commit()) resolved else null
    }

    /** The one directory an MMS PDU may ever live in. */
    fun pduDir(context: Context): File = File(context.cacheDir, PDU_DIR)

    /** Downloaded PDUs use filesDir so the system cannot evict unverified content as cache. */
    fun downloadDir(context: Context): File = File(context.filesDir, "pending_mms")

    /**
     * Record a transaction and return the opaque token to put in the callback.
     * Registration is durable before the caller hands anything to the platform.
     */
    @Synchronized
    fun register(
        context: Context,
        fileName: String,
        contentUri: Uri,
        messageId: Long = -1L,
        address: String? = null,
        transactionId: String? = null,
        persistentDownload: Boolean = false,
        subId: Int? = null,
    ): String {
        require(subId == null || (subId >= 0 && subId != Int.MAX_VALUE)) { "invalid subscription id" }
        require(!persistentDownload || messageId == -1L) { "persistent path is only for downloads" }
        require(isSafeName(fileName)) { "unsafe MMS PDU name" }
        pruneExpired(context)
        val token = newToken()
        val json = JSONObject().apply {
            put("messageId", messageId)
            put("fileName", fileName)
            put("contentUri", contentUri.toString())
            put("createdAt", System.currentTimeMillis())
            put("persistentDownload", persistentDownload)
            address?.let { put("address", it) }
            transactionId?.let { put("transactionId", it) }
            subId?.let { put("subId", it) }
        }
        check(prefs(context).edit().putString(token, json.toString()).commit()) {
            "Unable to record MMS transaction"
        }
        if (messageId == -1L) {
            // A failed enrollment leaves the durable record in place; sealing
            // and finish compare the registry again and must then retry.
            runCatching { PendingMmsResetJournal(context).include(setOf(token)) }
        }
        return token
    }

    /**
     * Resolve [token] and drop it in the same step. A second callback for the
     * same transaction — a platform retry or a replay by whoever else holds the
     * mutable `PendingIntent` — gets null and must do nothing.
     */
    @Synchronized
    fun consume(context: Context, token: String?): Record? {
        if (token.isNullOrEmpty()) return null
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return null
        val record = parse(token, raw) ?: return null
        if (record.messageId == -1L && resetBlocksDownload(context, raw)) return null
        if (!prefs.edit().remove(token).commit()) return null
        return record
    }

    internal sealed interface DownloadState {
        data class Ready(val record: Record) : DownloadState
        data object Deferred : DownloadState
        data object Unready : DownloadState
        data object Missing : DownloadState
        data object Invalid : DownloadState
    }

    @Synchronized
    internal fun inspectDownload(context: Context, token: String): DownloadState {
        val raw = try { prefs(context).getString(token, null) } catch (_: Exception) { return DownloadState.Invalid }
            ?: return DownloadState.Missing
        val record = parse(token, raw) ?: return DownloadState.Invalid
        if (record.messageId != -1L || !isSafeName(record.fileName)) return DownloadState.Invalid
        if (resetBlocksDownload(context, raw)) return DownloadState.Deferred
        return if (record.downloadReady) DownloadState.Ready(record) else DownloadState.Unready
    }

    internal sealed interface DownloadClaim {
        data class Claimed(val record: Record) : DownloadClaim
        data object Deferred : DownloadClaim
        data object Busy : DownloadClaim
        data object Unknown : DownloadClaim
    }

    /** Record a successful callback even when reset temporarily blocks processing. */
    @Synchronized
    internal fun claimForProcessing(context: Context, token: String?): DownloadClaim {
        if (token.isNullOrBlank()) return DownloadClaim.Unknown
        if (token in claimedDownloads) return DownloadClaim.Busy
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return DownloadClaim.Unknown
        val record = parse(token, raw) ?: return DownloadClaim.Unknown
        if (record.messageId != -1L || !isSafeName(record.fileName)) return DownloadClaim.Unknown
        val json = try { JSONObject(raw) } catch (_: Exception) { return DownloadClaim.Unknown }
        if (resetBlocksDownload(context, raw)) {
            if (!json.optBoolean("resetDeleted", false)) {
                // Retain the original authority if this durable update fails.
                prefs.edit().putString(token, json.put("downloadReady", true).toString()).commit()
            }
            return DownloadClaim.Deferred
        }
        val updated = json.put("downloadReady", true).toString()
        if (!prefs.edit().putString(token, updated).commit()) return DownloadClaim.Deferred
        claimedDownloads += token
        return DownloadClaim.Claimed(parse(token, updated) ?: run {
            claimedDownloads.remove(token)
            return DownloadClaim.Unknown
        })
    }

    @Synchronized
    fun claimDownloaded(context: Context, token: String?): Record? =
        (claimForProcessing(context, token) as? DownloadClaim.Claimed)?.record

    /** Preserve authority and private bytes when the platform reports a failed download. */
    @Synchronized
    internal fun retainFailedDownload(context: Context, token: String?): Record? {
        if (token.isNullOrBlank()) return null
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return null
        val record = parse(token, raw) ?: return null
        if (record.messageId != -1L || !isSafeName(record.fileName)) return null
        val json = try { JSONObject(raw) } catch (_: Exception) { return null }
        if (json.optBoolean("resetDeleted", false)) return null
        if (!record.downloadReady && !prefs.edit().putString(token, json.put("downloadFailed", true).toString()).commit()) return null
        return record
    }

    @Synchronized
    fun pendingDownloads(context: Context): List<Record> = prefs(context).all.mapNotNull { (token, raw) ->
        val text = raw as? String ?: return@mapNotNull null
        if (resetBlocksDownload(context, text)) return@mapNotNull null
        parse(token, text)?.takeIf { it.messageId == -1L && it.downloadReady && isSafeName(it.fileName) }
    }

    /** Includes downloads whose callback has not arrived; malformed authority blocks reset. */
    @Synchronized
    internal fun resetDownloadSnapshot(context: Context): List<Record>? {
        val result = mutableListOf<Record>()
        for ((token, value) in prefs(context).all) {
            if (!token.matches(Regex("[a-f0-9]{32}"))) return null
            val raw = value as? String ?: return null
            val json = try { JSONObject(raw) } catch (_: Exception) { return null }
            if (json.opt("messageId") !is Number || !json.has("fileName") || !json.has("contentUri")) return null
            val record = parse(token, raw) ?: return null
            if (record.messageId != -1L && record.messageId <= 0L) return null
            if (!isSafeName(record.fileName) || pduFile(context, record) == null || contentUriOf(context, record) == null) return null
            if (record.messageId == -1L) result += record
        }
        return result.sortedWith(compareBy(Record::createdAt, Record::token))
    }

    internal sealed interface NotificationStage {
        data class Stored(val token: String) : NotificationStage
        data object Suppressed : NotificationStage
        data object Retry : NotificationStage
    }

    /** Called at broadcast arrival, before asynchronous work is started. */
    @Synchronized
    internal fun stageIncomingNotification(context: Context, pdu: ByteArray, subId: Int? = null): NotificationStage {
        if (pdu.isEmpty() || pdu.size > com.messages.core.mms.MmsPduParser.MAX_PDU_BYTES) return NotificationStage.Retry
        val fingerprint = MmsResetTombstones.digest(pdu)
        val suppressed = try { MmsResetTombstones(context).blocks(null, null, fingerprint) } catch (_: Exception) { null }
        if (suppressed == true) return NotificationStage.Suppressed
        val journal = PendingMmsResetJournal(context)
        val resetActive = suppressed == null || try { journal.read() != null } catch (_: Exception) { true }
        val token = PrivateWapQueue(context).stage(pdu, resetActive, subId) ?: return NotificationStage.Retry
        if (resetActive) runCatching { journal.include(setOf("w$token")) }
        return NotificationStage.Stored(token)
    }

    /** Links a staged notification only to the matching registered download. */
    @Synchronized
    internal fun linkIncomingNotification(context: Context, wapToken: String, downloadToken: String): Boolean {
        val record = resetDownloadSnapshot(context)?.singleOrNull { it.token == downloadToken } ?: return false
        val queue = PrivateWapQueue(context)
        val entry = queue.read(wapToken) ?: return false
        val notification = try { com.messages.core.mms.MmsPduParser.parseNotificationInd(entry.pdu) } finally { entry.pdu.fill(0) }
            ?: return false
        if (notification.transactionId != record.transactionId || notification.from != record.address ||
            (entry.downloadCreatedAt != null && entry.downloadCreatedAt != record.createdAt)) return false
        return queue.link(wapToken, downloadToken, record.createdAt)
    }

    /** A notification observed during reset needs a durable keep decision before saving. */
    @Synchronized
    internal fun linkedNotificationsSafeToProcess(context: Context, token: String): Boolean {
        if (token !in claimedDownloads) return false
        val raw = prefs(context).getString(token, null) ?: return false
        val record = parse(token, raw) ?: return false
        if (record.messageId != -1L || resetBlocksDownload(context, raw)) return false
        val queue = PrivateWapQueue(context)
        val tokens = queue.planTokens() ?: return false
        for (planToken in tokens) {
            val wapToken = planToken.drop(1)
            val entry = queue.read(wapToken) ?: return false
            val linked = entry.downloadToken == token
            val needsDecision = entry.duringReset && !entry.resetKept
            entry.pdu.fill(0)
            if (linked && (needsDecision || !linkIncomingNotification(context, wapToken, token))) return false
        }
        return true
    }

    /** Remove only matching linked notifications after verified save or exact reset suppression. */
    @Synchronized
    internal fun cleanupLinkedNotifications(context: Context, token: String, suppressedSha256: String? = null): Boolean {
        if (token !in claimedDownloads) return false
        val raw = prefs(context).getString(token, null) ?: return false
        val record = parse(token, raw) ?: return false
        if (record.messageId != -1L || resetBlocksDownload(context, raw)) return false
        val tombstones = MmsResetTombstones(context)
        if (suppressedSha256 != null && !tombstones.blocks(null, suppressedSha256)) return false
        val queue = PrivateWapQueue(context)
        val tokens = queue.planTokens() ?: return false
        for (planToken in tokens) {
            val wapToken = planToken.drop(1)
            val entry = queue.read(wapToken) ?: return false
            val linked = entry.downloadToken == token
            val needsDecision = entry.duringReset && !entry.resetKept
            entry.pdu.fill(0)
            if (!linked) continue
            if (suppressedSha256 == null && needsDecision) return false
            if (!linkIncomingNotification(context, wapToken, token)) return false
            if (suppressedSha256 != null && !tombstones.addWapFingerprint(wapToken)) return false
            if (!queue.deleteAfterLinkedCompletion(wapToken)) return false
        }
        return true
    }

    internal sealed interface NotificationDownloadPlan {
        data class Prepared(val record: Record, val location: String, val uri: Uri) : NotificationDownloadPlan
        data object Deferred : NotificationDownloadPlan
        data object Suppressed : NotificationDownloadPlan
        data object Retry : NotificationDownloadPlan
    }

    /** Prepare durable authority and an immutable link before any platform handoff. */
    @Synchronized
    internal fun prepareNotificationDownload(context: Context, wapToken: String, uriForFile: (File) -> Uri): NotificationDownloadPlan {
        val journal = PendingMmsResetJournal(context)
        if (try { journal.read() != null } catch (_: Exception) { true }) return NotificationDownloadPlan.Deferred
        if (MmsResetTombstones(context).blocks(null, null, wapToken)) return NotificationDownloadPlan.Suppressed
        val queue = PrivateWapQueue(context)
        val entry = queue.read(wapToken) ?: return NotificationDownloadPlan.Retry
        try {
            if (entry.duringReset && !entry.resetKept) return NotificationDownloadPlan.Deferred
            val notification = com.messages.core.mms.MmsPduParser.parseNotificationInd(entry.pdu) ?: return NotificationDownloadPlan.Retry
            val location = notification.contentLocation?.takeIf { it.isNotBlank() } ?: return NotificationDownloadPlan.Retry
            // A carrier transaction alone can be reused; retain the notification privately.
            if (MmsResetTombstones(context).blocks(notification.transactionId, null)) return NotificationDownloadPlan.Deferred
            val dir = downloadDir(context)
            if (!dir.isDirectory && !dir.mkdirs()) return NotificationDownloadPlan.Retry
            val fileName = "mms_${wapToken}.pdu"
            val target = File(dir, fileName)
            if (!isContained(dir, target)) return NotificationDownloadPlan.Retry
            val uri = try { uriForFile(target) } catch (_: Exception) { return NotificationDownloadPlan.Retry }
            if (uri.scheme != "content" || uri.authority != "${context.packageName}.fileprovider") return NotificationDownloadPlan.Retry
            val records = resetDownloadSnapshot(context) ?: return NotificationDownloadPlan.Retry
            val candidates = records.filter { it.fileName == fileName && it.persistentDownload }
            if (candidates.size > 1) return NotificationDownloadPlan.Retry
            var record = entry.downloadToken?.let { linked -> records.singleOrNull { it.token == linked } }
            // Registration is committed before linking. A missing linked record is
            // therefore ambiguous; recreating it could start a second download.
            if (entry.downloadToken != null && record == null) return NotificationDownloadPlan.Retry
            if (record == null && candidates.isNotEmpty()) record = candidates.single()
            if (record == null) {
                val token = register(context, fileName, uri, address = notification.from,
                    transactionId = notification.transactionId, persistentDownload = true, subId = entry.subId)
                record = resetDownloadSnapshot(context)?.singleOrNull { it.token == token } ?: return NotificationDownloadPlan.Retry
            } else if (record.subId == null && entry.subId != null) {
                val existingRaw = prefs(context).getString(record.token, null) ?: return NotificationDownloadPlan.Retry
                val updated = JSONObject(existingRaw).put("subId", entry.subId).toString()
                if (!prefs(context).edit().putString(record.token, updated).commit()) return NotificationDownloadPlan.Retry
                record = resetDownloadSnapshot(context)?.singleOrNull { it.token == record.token } ?: return NotificationDownloadPlan.Retry
            }
            if (record.fileName != fileName || !record.persistentDownload || record.contentUri != uri.toString() ||
                record.address != notification.from || record.transactionId != notification.transactionId ||
                (entry.subId != null && record.subId != entry.subId) ||
                (entry.downloadToken != null && entry.downloadToken != record.token) ||
                (entry.downloadCreatedAt != null && entry.downloadCreatedAt != record.createdAt)) return NotificationDownloadPlan.Retry
            if (!linkIncomingNotification(context, wapToken, record.token)) return NotificationDownloadPlan.Retry
            return NotificationDownloadPlan.Prepared(record, location, uri)
        } catch (_: Exception) {
            return NotificationDownloadPlan.Retry
        } finally { entry.pdu.fill(0) }
    }

    internal enum class NotificationHandoff { STARTED, IN_FLIGHT, DEFERRED, UNCERTAIN, RETRY }

    /** Serialize the platform handoff with reset; never repeat an uncertain handoff automatically. */
    @Synchronized
    internal fun handoffNotificationDownload(context: Context, wapToken: String, uriForFile: (File) -> Uri,
        handToPlatform: (NotificationDownloadPlan.Prepared) -> Unit): NotificationHandoff {
        val plan = when (val prepared = prepareNotificationDownload(context, wapToken, uriForFile)) {
            is NotificationDownloadPlan.Prepared -> prepared
            NotificationDownloadPlan.Deferred, NotificationDownloadPlan.Suppressed -> return NotificationHandoff.DEFERRED
            NotificationDownloadPlan.Retry -> return NotificationHandoff.RETRY
        }
        val prefs = prefs(context)
        val raw = prefs.getString(plan.record.token, null) ?: return NotificationHandoff.RETRY
        val current = parse(plan.record.token, raw) ?: return NotificationHandoff.RETRY
        if (resetBlocksDownload(context, raw)) return NotificationHandoff.DEFERRED
        if (current.downloadReady) return NotificationHandoff.IN_FLIGHT
        val state = JSONObject(raw)
        val now = System.currentTimeMillis()
        if (current.downloadStarted) {
            // Keep a lease across process death. Only re-request an empty destination
            // after an explicit failure or expiry. Never overwrite downloaded bytes.
            val failed = state.optBoolean("downloadFailed")
            if (!failed && now - state.optLong("startedAt", current.createdAt) < 60 * 60_000L)
                return NotificationHandoff.IN_FLIGHT
            val file = pduFile(context, current) ?: return NotificationHandoff.RETRY
            if (!TelephonyGrants.revokeChecked(context, plan.uri)) return NotificationHandoff.RETRY
            if (file.exists()) {
                if (!file.isFile) return NotificationHandoff.RETRY
                if (file.length() > 0) {
                    val bytes = com.messages.core.io.BoundedRead.readFile(file, com.messages.core.mms.MmsPduParser.MAX_PDU_BYTES)
                        ?: return NotificationHandoff.RETRY
                    try {
                        val parsed = com.messages.core.mms.MmsPduParser.parseRetrieveConfStrict(bytes)
                            ?: return NotificationHandoff.RETRY
                        parsed.attachments.forEach { it.data.fill(0) }
                    } finally { bytes.fill(0) }
                    if (!prefs.edit().putString(current.token, state.put("downloadReady", true).toString()).commit())
                        return NotificationHandoff.RETRY
                    return NotificationHandoff.IN_FLIGHT
                }
            }
        }
        val updated = state.put("downloadStarted", true).put("downloadFailed", false).put("startedAt", now).toString()
        if (!prefs.edit().putString(current.token, updated).commit()) return NotificationHandoff.RETRY
        return try {
            handToPlatform(plan.copy(record = parse(current.token, updated) ?: return NotificationHandoff.RETRY))
            NotificationHandoff.STARTED
        } catch (_: Exception) {
            // Binder failure can occur after the platform accepted the request.
            NotificationHandoff.UNCERTAIN
        }
    }

    private fun resetPlanTokens(context: Context): Set<String>? {
        val records = resetDownloadSnapshot(context) ?: return null
        val notifications = PrivateWapQueue(context).planTokens() ?: return null
        return records.map { it.token }.toSet() + notifications
    }

    /** Persist the normal-space decision before the reset plan disappears. */
    @Synchronized
    internal fun markNotificationKeptAfterReset(context: Context, planToken: String): Boolean {
        if (!planToken.matches(Regex("w[a-f0-9]{64}"))) return false
        val plan = try { PendingMmsResetJournal(context).read() } catch (_: Exception) { null } ?: return false
        if (!plan.sealed || !plan.wiped || plan.dispositions[planToken] != PendingMmsResetJournal.KEEP) return false
        val wapToken = planToken.drop(1)
        val queue = PrivateWapQueue(context)
        val entry = queue.read(wapToken) ?: return false
        val linked = entry.downloadToken
        entry.pdu.fill(0)
        if (linked == null || !linkIncomingNotification(context, wapToken, linked)) return false
        return queue.markKeptAfterReset(wapToken)
    }

    @Synchronized
    internal fun discardNotificationForConfirmedReset(context: Context, planToken: String): Boolean {
        if (!planToken.matches(Regex("w[a-f0-9]{64}"))) return false
        val plan = try { PendingMmsResetJournal(context).read() } catch (_: Exception) { null } ?: return false
        if (!plan.sealed || plan.dispositions[planToken] != PendingMmsResetJournal.DELETE ||
            !MmsResetTombstones(context).recordedForToken(planToken)) return false
        return PrivateWapQueue(context).deleteForConfirmedReset(planToken.drop(1))
    }

    /** Call only after explicit reset confirmation. Snapshot and barrier installation share the registry lock. */
    @Synchronized
    internal fun beginConfirmedReset(context: Context): Boolean {
        if (claimedDownloads.isNotEmpty()) return false
        val tokens = resetPlanTokens(context) ?: return false
        return try { PendingMmsResetJournal(context).begin(tokens) }
            catch (_: Exception) { false }
    }

    /** Include registrations seen before sealing; callers must classify each new token. */
    @Synchronized
    internal fun includeResetDownloads(context: Context): Boolean {
        if (claimedDownloads.isNotEmpty()) return false
        val tokens = resetPlanTokens(context) ?: return false
        return try { PendingMmsResetJournal(context).include(tokens) }
            catch (_: Exception) { false }
    }

    /** Sealing compares the live registry while registrations are excluded by the same lock. */
    @Synchronized
    internal fun sealConfirmedReset(context: Context): Boolean {
        if (claimedDownloads.isNotEmpty()) return false
        val tokens = resetPlanTokens(context) ?: return false
        return try { PendingMmsResetJournal(context).seal(tokens) }
            catch (_: Exception) { false }
    }

    /** Compare and close the plan under the same lock used by registration. */
    @Synchronized
    internal fun finishConfirmedReset(context: Context): Boolean {
        if (claimedDownloads.isNotEmpty()) return false
        val tokens = resetPlanTokens(context) ?: return false
        return try {
            val journal = PendingMmsResetJournal(context)
            journal.include(tokens) && journal.finish()
        } catch (_: Exception) { false }
    }

    @Synchronized
    fun releaseDownload(token: String) { claimedDownloads.remove(token) }

    /** Removing the authority is permitted only after the saved message was verified. */
    @Synchronized
    fun finishDownload(context: Context, token: String, verified: Boolean): Record? {
        if (!verified) return null
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return null
        val record = parse(token, raw) ?: return null
        if (record.messageId != -1L || !record.downloadReady || resetBlocksDownload(context, raw)) return null
        if (!prefs.edit().remove(token).commit()) return null
        claimedDownloads.remove(token)
        return record
    }

    /** Record that verified copies were removed before dropping their Room checkpoint. */
    @Synchronized
    internal fun markVerifiedFilesRemoved(context: Context, token: String, messageId: Long, sha256: String): Boolean {
        if (token !in claimedDownloads || messageId <= 0 || !sha256.matches(Regex("[a-f0-9]{64}"))) return false
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return false
        val record = parse(token, raw) ?: return false
        if (record.messageId != -1L || !record.downloadReady || resetBlocksDownload(context, raw) || !verifiedCopiesAbsent(context, record)) return false
        if (record.cleanupMessageId != null) return record.cleanupMessageId == messageId && record.cleanupSha256 == sha256
        val json = JSONObject(raw).put("cleanupMessageId", messageId).put("cleanupSha256", sha256)
        return prefs.edit().putString(token, json.toString()).commit()
    }

    /** Final authority is removed only after matching cleanup metadata is durable. */
    @Synchronized
    internal fun finishRecordedCleanup(context: Context, token: String, messageId: Long, sha256: String): Boolean {
        if (token !in claimedDownloads) return false
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return false
        val record = parse(token, raw) ?: return false
        if (record.messageId != -1L || record.cleanupMessageId != messageId || record.cleanupSha256 != sha256 ||
            resetBlocksDownload(context, raw) || !verifiedCopiesAbsent(context, record)) return false
        if (!prefs.edit().remove(token).commit()) return false
        claimedDownloads.remove(token)
        return true
    }

    /** Mark an exact redelivery of a confirmed reset deletion before removing copies. */
    @Synchronized
    internal fun markSuppressedDownload(context: Context, token: String, sha256: String): Boolean {
        if (token !in claimedDownloads || !sha256.matches(Regex("[a-f0-9]{64}"))) return false
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return false
        val record = parse(token, raw) ?: return false
        if (record.messageId != -1L || !record.downloadReady || record.cleanupMessageId != null ||
            resetBlocksDownload(context, raw) || !MmsResetTombstones(context).blocks(null, sha256)) return false
        if (record.suppressedSha256 != null) return record.suppressedSha256 == sha256
        return prefs.edit().putString(token, JSONObject(raw).put("suppressedSha256", sha256).toString()).commit()
    }

    @Synchronized
    internal fun finishSuppressedDownload(context: Context, token: String, sha256: String): Boolean {
        if (token !in claimedDownloads) return false
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return false
        val record = parse(token, raw) ?: return false
        if (record.messageId != -1L || record.suppressedSha256 != sha256 || resetBlocksDownload(context, raw) ||
            !MmsResetTombstones(context).blocks(null, sha256) || !verifiedCopiesAbsent(context, record)) return false
        if (!prefs.edit().remove(token).commit()) return false
        claimedDownloads.remove(token)
        return true
    }

    private fun verifiedCopiesAbsent(context: Context, record: Record): Boolean {
        val source = pduFile(context, record) ?: return false
        val downloadDirectory = if (record.persistentDownload) downloadDir(context) else pduDir(context)
        val staged = PrivateMmsFiles(File(context.filesDir, "mms_incoming_staged"), downloadDirectory,
            com.messages.core.mms.MmsPduParser.MAX_PDU_BYTES.toLong()).resolve(record.token) ?: return false
        return !source.exists() && !staged.exists()
    }

    /** A reset plan is a barrier for all pending downloads, including newly arriving ones. */
    private fun resetBlocksDownload(context: Context, raw: String): Boolean = try {
        JSONObject(raw).optBoolean("resetDeleted", false) || PendingMmsResetJournal(context).read() != null
    } catch (_: Exception) { true }

    /** Only a sealed confirmed plan may discard an explicitly marked download. */
    @Synchronized
    internal fun discardForConfirmedReset(context: Context, token: String): Boolean {
        val plan = try { PendingMmsResetJournal(context).read() } catch (_: Exception) { null } ?: return false
        if (!plan.sealed || plan.dispositions[token] != PendingMmsResetJournal.DELETE || token in claimedDownloads) return false
        if (!MmsResetTombstones(context).recordedForToken(token)) return false
        val prefs = prefs(context)
        val raw = prefs.getString(token, null) ?: return false
        val record = parse(token, raw) ?: return false
        if (record.messageId != -1L) return false
        val json = try { JSONObject(raw) } catch (_: Exception) { return false }
        if (json.optBoolean("resetDeleted", false)) return true
        val uri = contentUriOf(context, record) ?: return false
        if (!TelephonyGrants.revokeChecked(context, uri)) return false
        val source = pduFile(context, record) ?: return false
        val staging = File(context.filesDir, "mms_incoming_staged")
        val downloadDirectory = if (record.persistentDownload) downloadDir(context) else pduDir(context)
        val files = PrivateMmsFiles(staging, downloadDirectory, com.messages.core.mms.MmsPduParser.MAX_PDU_BYTES.toLong())
        if (!files.deleteAfterConfirmedReset(token, source)) return false
        return prefs.edit().putString(token, json.put("resetDeleted", true).toString()).commit()
    }

    /** Remove the tombstone only after the durable reset plan records deletion. */
    @Synchronized
    internal fun finishResetDiscard(context: Context, token: String): Boolean {
        val plan = try { PendingMmsResetJournal(context).read() } catch (_: Exception) { null } ?: return false
        if (!plan.sealed || plan.dispositions[token] != PendingMmsResetJournal.DELETED) return false
        val prefs = prefs(context)
        val raw = prefs.getString(token, null)
        if (raw != null) {
            val record = parse(token, raw) ?: return false
            if (record.messageId != -1L || !runCatching { JSONObject(raw).optBoolean("resetDeleted", false) }.getOrDefault(false)) return false
            if (!prefs.edit().remove(token).commit()) return false
        }
        return MmsResetTombstones(context).forgetToken(token)
    }

    @androidx.annotation.VisibleForTesting
    @Synchronized
    internal fun resetDownloadClaimsForTests() { claimedDownloads.clear() }

    /**
     * The PDU file for [record], or null when it does not resolve to a real
     * child of [pduDir]. Callers must treat null as "no file", never as a
     * reason to fall back to a path from the intent.
     */
    fun pduFile(context: Context, record: Record): File? {
        if (!isSafeName(record.fileName)) return null
        val dir = if (record.persistentDownload) downloadDir(context) else pduDir(context)
        val file = File(dir, record.fileName)
        return if (isContained(dir, file)) file else null
    }

    /**
     * The grant target for [record], but only if it really is one of our own
     * FileProvider URIs. Anything else is not ours to revoke.
     */
    fun contentUriOf(context: Context, record: Record): Uri? {
        val uri = runCatching { Uri.parse(record.contentUri) }.getOrNull() ?: return null
        val expected = "${context.packageName}.fileprovider"
        return uri.takeIf { it.scheme == "content" && it.authority == expected }
    }

    /**
     * The transaction is over: delete the temp PDU and drop the telephony
     * grants. Safe to call more than once.
     */
    fun settle(context: Context, record: Record) {
        pduFile(context, record)?.let { runCatching { it.delete() } }
        contentUriOf(context, record)?.let { TelephonyGrants.revoke(context, it) }
    }

    /**
     * Settle expired sends. Download records remain until a callback or verified
     * receive processing explicitly finishes them, even before bytes arrive.
     */
    @Synchronized
    fun pruneExpired(context: Context, now: Long = System.currentTimeMillis()) {
        val prefs = prefs(context)
        val cutoff = now - MAX_AGE_MS
        val stale = prefs.all.mapNotNull { (token, raw) ->
            parse(token, raw as? String ?: return@mapNotNull null)
                ?.takeIf { record ->
                    val unfinishedDownload = record.messageId == -1L
                    record.createdAt < cutoff && !unfinishedDownload
                }
        }
        if (stale.isNotEmpty()) {
            val editor = prefs.edit()
            stale.forEach { editor.remove(it.token) }
            editor.commit()
            stale.forEach { settle(context, it) }
        }
        // Orphans: a PDU whose record was already consumed but whose delete
        // failed, or one written by a build that predates this registry.
        runCatching {
            val referenced = prefs.all.mapNotNull { (token, raw) ->
                parse(token, raw as? String ?: return@mapNotNull null)?.fileName
            }.toSet()
            pduDir(context).listFiles()?.forEach { file ->
                // Untracked downloads may be the only copy after a process death.
                if (file.isFile && !file.name.startsWith("mms_") && file.name !in referenced && file.lastModified() < cutoff) file.delete()
            }
        }
    }

    /**
     * A PDU name must be a plain file name. Checked on the way in *and* on the
     * way out, so neither a caller nor a rewritten preference file can turn it
     * into a traversal.
     */
    internal fun isSafeName(name: String): Boolean =
        name.isNotEmpty() &&
            name.length <= 128 &&
            !name.contains('/') &&
            !name.contains('\\') &&
            !name.contains("..") &&
            name != "." &&
            name.none { it == ' ' }

    internal fun isContained(dir: File, file: File): Boolean = runCatching {
        val root = dir.canonicalFile.path + File.separator
        file.canonicalFile.path.startsWith(root)
    }.getOrDefault(false)

    private fun parse(token: String, raw: String): Record? = runCatching {
        val json = JSONObject(raw)
        val hasCleanupId = json.has("cleanupMessageId")
        val hasCleanupHash = json.has("cleanupSha256")
        require(hasCleanupId == hasCleanupHash)
        val cleanupId = if (hasCleanupId) json.getLong("cleanupMessageId") else null
        val cleanupHash = if (hasCleanupHash) json.getString("cleanupSha256") else null
        require(cleanupId == null || (cleanupId > 0 && cleanupHash != null && cleanupHash.matches(Regex("[a-f0-9]{64}"))))
        val suppressedHash = if (json.has("suppressedSha256")) json.getString("suppressedSha256") else null
        require(suppressedHash == null || (cleanupId == null && suppressedHash.matches(Regex("[a-f0-9]{64}"))))
        val resolved = if (json.has("resolvedTransactionId")) json.getString("resolvedTransactionId") else null
        require(resolved == null || (json.optString("transactionId").isBlank() && resolved.matches(Regex("V4PDU-[a-f0-9]{64}"))))
        val subId = if (json.has("subId") && !json.isNull("subId")) {
            val value = json.get("subId")
            require(value is Int && value >= 0 && value != Int.MAX_VALUE)
            value
        } else null
        Record(
            token = token,
            messageId = json.optLong("messageId", -1L),
            fileName = json.optString("fileName"),
            contentUri = json.optString("contentUri"),
            address = json.optString("address").takeIf { it.isNotEmpty() },
            transactionId = json.optString("transactionId").takeIf { it.isNotEmpty() },
            createdAt = json.optLong("createdAt", 0L),
            downloadReady = json.optBoolean("downloadReady", false),
            persistentDownload = json.optBoolean("persistentDownload", false),
            downloadStarted = json.optBoolean("downloadStarted", false),
            cleanupMessageId = cleanupId,
            cleanupSha256 = cleanupHash,
            suppressedSha256 = suppressedHash,
            resolvedTransactionId = resolved,
            subId = subId,
        )
    }.getOrNull()

    private fun newToken(): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
