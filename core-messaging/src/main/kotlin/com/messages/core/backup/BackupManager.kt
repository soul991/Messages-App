package com.messages.core.backup

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
import androidx.room.withTransaction
import com.messages.core.io.BoundedRead
import kotlinx.serialization.json.encodeToStream
import com.messages.core.MessageRepository
import com.messages.core.cleanup.OtpCleanup
import com.messages.core.db.ConversationEntity
import com.messages.core.db.MessageEntity
import com.messages.core.db.SenderReputationEntity
import com.messages.core.db.Spaces
import com.messages.core.db.UserRuleEntity
import com.messages.core.media.MediaRef
import com.messages.core.secret.LockedContent
import com.messages.core.secret.LockedWriteBlockedException
import com.messages.core.secret.SecretSpace
import com.messages.protection.Category
import com.messages.protection.PatternMatcher
import com.messages.protection.ProtectedLabel
import com.messages.protection.SafeRegexPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Local backup/restore (§8.2): one JSON document with messages (the local
 * index, including categories/labels/explanations), settings, user rules,
 * sender reputations, per-conversation prefs, and any imported pattern pack.
 * Restore is additive and idempotent — existing messages are never
 * overwritten or deleted (§6), duplicates are skipped.
 */
object BackupManager {
    // Concurrent retries must not take the same pre-insert snapshot.
    private val importMutex = Mutex()


    const val FORMAT_VERSION = 1

    /** §8.3 spam-backup mode: everything, nothing, or a hand-picked set. */
    enum class SpamMode { ON, OFF, CUSTOM }

    /**
     * LocalArchive opts into media and requires a complete export. Drive uses
     * the user's media and spam selections.
     */
    data class ExportOptions(
        /** Checkpoint cut: only messages with timestamp <= upTo. Null = all. */
        val upTo: Long? = null,
        val spamMode: SpamMode = SpamMode.ON,
        /** Message ids to keep when [spamMode] is CUSTOM. */
        val customSpamIds: Set<Long> = emptySet(),
        /** Bundle MMS media files into the backup (separate toggle, §8.3). */
        val includeMedia: Boolean = false,
        /** Refuse incomplete snapshots before writing to local storage or Drive. */
        val requireComplete: Boolean = false,
    )

    @Serializable
    data class BackupMessage(
        val address: String,
        val body: String,
        val timestamp: Long,
        val isOutgoing: Boolean,
        val read: Boolean,
        val category: String,
        val dangerous: Boolean,
        val fraudWarning: Boolean,
        val protectedLabel: String,
        val score: Int,
        val matchedPatternIds: String,
        val matchedComboIds: String,
        val explanations: String,
        val starred: Boolean,
        /** §6.4/§8.3: trash items travel in backups *as trash*, with purge clock intact. */
        val trashed: Boolean = false,
        val trashedAt: Long? = null,
        /** §8.3 media toggle: name of this message's blob in [BackupFile.media]. */
        val mediaFileName: String? = null,
        val mediaMimeType: String? = null,
        // Older archives only identified media when its bytes were included.
        val isMms: Boolean = false,
    )

    @Serializable
    data class BackupConversationPrefs(
        val address: String,
        val pinned: Boolean,
        val archived: Boolean,
        val muted: Boolean,
        val locked: Boolean,
    )

    @Serializable
    data class BackupRule(
        val position: Int,
        val kind: String,
        val target: String,
        val pattern: String,
        val category: String,
    )

    @Serializable
    data class BackupReputation(
        val address: String,
        val score: Int,
        val userMarkedSpamCount: Int,
        val userMarkedNotSpamCount: Int,
    )

    @Serializable
    data class BackupFile(
        val formatVersion: Int,
        val exportedAtMillis: Long,
        /** "settings" prefs worth carrying across devices. */
        val sensitivity: String,
        val otpAutoDelete: Boolean,
        val hidePreviews: Boolean,
        val patternLibraryVersion: Int,
        /** Full imported pattern pack, when one is active (§7.5). */
        val importedPatternPack: String? = null,
        val rules: List<BackupRule>,
        val reputations: List<BackupReputation>,
        val conversationPrefs: List<BackupConversationPrefs>,
        val messages: List<BackupMessage>,
        /** §8.3 media toggle: fileName → base64 file bytes. Empty when off. */
        val media: Map<String, String> = emptyMap(),
        /**
         * Secret locked space: the locked chats travel as a separately-
         * encrypted sub-envelope (base64 of a [BackupCrypto] blob whose data
         * key is wrapped under the locked-space credential's PBKDF2 KEK).
         * Undecryptable without the original secret code — someone with mere
         * account access restores the normal chats but gets only an opaque
         * "locked chats present" state.
         */
        val lockedEnvelope: String? = null,
        /** Serialized [SecretSpace.PendingAuth] — the credential's verifier +
         *  salts travel with the backup so a fresh device can run the prompt. */
        val lockedAuth: String? = null,
    )

    /** Plaintext payload INSIDE the locked sub-envelope. */
    @Serializable
    data class LockedPayload(
        val messages: List<BackupMessage>,
        val conversationPrefs: List<BackupConversationPrefs> = emptyList(),
        /** Every locked conversation's address — recreates the routing rule
         *  even for a "New locked chat" that has no messages yet. */
        val lockedAddresses: List<String> = emptyList(),
        /**
         * R-12: locked MMS attachments, Base64 by file name, carried INSIDE the
         * credential-encrypted sub-envelope. Previously locked rows were
         * serialized with a null media name and no map at all, so users were
         * told their locked chats were backed up while every attachment was
         * silently dropped. Defaulted for backwards compatibility with
         * envelopes written before this field existed.
         */
        val media: Map<String, String> = emptyMap(),
    )

    data class ImportStats(
        val messagesRestored: Int,
        val messagesSkipped: Int,
        val rulesRestored: Int,
        val reputationsRestored: Int,
        /** Locked chats imported straight into the locked space (same credential). */
        val lockedRestored: Int = 0,
        /** A locked envelope is waiting for its secret code to be entered. */
        val lockedPending: Boolean = false,
        /** Local credentials belong to a different space. Keep this archive for separate recovery. */
        val lockedConflict: Boolean = false,
    )

    // internal so serializer round-trip tests use the exact production config.
    internal val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun export(
        context: Context,
        options: ExportOptions = ExportOptions(),
        onMessageProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): String = withContext(Dispatchers.IO) {
        val repo = MessageRepository.get(context)
        val db = repo.db
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val budget = if (options.requireComplete) RestoreBudget.forDevice(context) else null
        val limit = budget?.maxExpandedBytes ?: Limits.MAX_JSON_CHARS
        val importedPack = java.io.File(context.filesDir, "patterns_imported.json")
            .takeIf { it.exists() }?.let {
                BoundedRead.readFile(it, limit)?.toString(Charsets.UTF_8)
                    ?: throw ExportLimitException(ExportFailureReason.BACKUP_TOO_LARGE, "Cannot read pattern pack")
            }

        // One consistent snapshot. Discard excluded rows page by page and reject oversized
        // histories before retaining the entire table or constructing a JSON string.
        val lockedRows = ArrayList<MessageEntity>()
        val included = ArrayList<MessageEntity>()
        db.withTransaction {
            var afterId = Long.MIN_VALUE
            var size = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val page = db.messages().exportPage(afterId)
                if (page.isEmpty()) break
                afterId = page.last().id
                for (row in page) {
                    if (row.sendStatus == "SCHEDULED" || (options.upTo != null && row.timestamp > options.upTo)) continue
                    val locked = row.space == Spaces.LOCKED
                    if (!locked && row.category == "SPAM" && (options.spamMode == SpamMode.OFF ||
                            (options.spamMode == SpamMode.CUSTOM && row.id !in options.customSpamIds))
                    ) continue
                    // Conservative lower bound on field names plus retained strings.
                    size += 192L + row.body.length + row.address.length + row.explanations.length +
                        row.matchedPatternIds.length + row.matchedComboIds.length
                    if (size > limit) throw ExportLimitException(ExportFailureReason.BACKUP_TOO_LARGE, "History too large")
                    if (locked) lockedRows += row else included += row
                }
            }
        }
        included.sortBy { it.timestamp }
        lockedRows.sortBy { it.timestamp }

        val media = LinkedHashMap<String, String>()
        val mediaNames = HashMap<Long, String>()
        var mediaBytes = 0L
        if (options.includeMedia) {
            included.forEach { msg ->
                val ref = msg.mediaUri ?: return@forEach
                currentCoroutineContext().ensureActive()
                val part = readMedia(context, ref)
                if (part == null) {
                    if (options.requireComplete) {
                        throw ExportLimitException(
                            ExportFailureReason.ATTACHMENT_UNAVAILABLE,
                            "An attachment is unavailable or too large to back up",
                        )
                    }
                    return@forEach
                }
                val (fileName, bytes) = part
                mediaBytes += bytes.size
                if (budget != null && (mediaBytes > budget.maxMediaBytes ||
                        mediaBytes * 4 > budget.maxExpandedBytes * 3L ||
                        media.size >= Limits.MAX_MEDIA_FILES)
                ) {
                    throw ExportLimitException(
                        ExportFailureReason.ATTACHMENTS_TOO_LARGE,
                        "The attachments are too large to restore on this device",
                    )
                }
                val name = "${msg.id}_$fileName"
                media[name] = java.util.Base64.getEncoder().encodeToString(bytes)
                mediaNames[msg.id] = name
            }
        }

        val backup = BackupFile(
            formatVersion = FORMAT_VERSION,
            exportedAtMillis = System.currentTimeMillis(),
            sensitivity = prefs.getString("sensitivity", "DEFAULT")!!,
            otpAutoDelete = prefs.getBoolean("otp_auto_delete", false),
            hidePreviews = prefs.getBoolean("hide_previews", false),
            patternLibraryVersion = repo.engine.libraryVersion,
            importedPatternPack = importedPack,
            rules = db.userRules().all().map {
                BackupRule(it.position, it.kind, it.target, it.pattern, it.category)
            },
            reputations = db.reputation().all().map {
                BackupReputation(it.address, it.score, it.userMarkedSpamCount, it.userMarkedNotSpamCount)
            },
            conversationPrefs = db.conversations().allConversations()
                .filter { it.space == Spaces.NORMAL }
                .filter { it.pinned || it.archived || it.muted || it.locked }
                .map { BackupConversationPrefs(it.address, it.pinned, it.archived, it.muted, it.locked) },
            messages = included.mapIndexed { index, it ->
                onMessageProgress?.invoke(index + 1, included.size)
                toBackupMessage(it, mediaNames[it.id])
            },
            media = media,
            lockedEnvelope = lockedEnvelope(context, lockedRows, budget, mediaBytes, media.size)?.let {
                java.util.Base64.getEncoder().encodeToString(it)
            },
            lockedAuth = (SecretSpace.pendingAuth(context) ?: SecretSpace.authForBackup(context))
                ?.serialize(),
        )
        if (budget != null) validate(backup, budget)
        encodeBounded(BackupFile.serializer(), backup, limit, ExportFailureReason.BACKUP_TOO_LARGE)
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    internal fun <T> encodeBounded(
        serializer: kotlinx.serialization.SerializationStrategy<T>, value: T,
        limit: Int, reason: ExportFailureReason,
    ): String {
        val buffer = object : java.io.ByteArrayOutputStream() {
            private fun reserve(n: Int) {
                if (n > limit - count) throw ExportLimitException(reason, "Backup exceeds the restore limit")
            }
            override fun write(b: Int) {
                reserve(1)
                super.write(b)
            }
            override fun write(bytes: ByteArray, off: Int, len: Int) {
                reserve(len)
                super.write(bytes, off, len)
            }
        }
        json.encodeToStream(serializer, value, buffer)
        return buffer.toString("UTF-8")
    }

    fun requireRestorableSize(context: Context, bytes: Int) {
        if (bytes > RestoreBudget.forDevice(context).maxExpandedBytes) {
            throw ExportLimitException(ExportFailureReason.BACKUP_TOO_LARGE, "Encrypted backup exceeds the restore limit")
        }
    }

    /**
     * V2-25: `mediaUri` names either a file we own (live send/receive) or a
     * `content://mms/part/…` row the historical backfill referenced in place.
     * Both belong in the snapshot, but only the file form can be measured with
     * `File.length()` — provider-backed media goes through the bounded reader,
     * which stops at the ceiling instead of allocating first. Returns the name
     * to store it under and its bytes, or null when it is missing, too large,
     * or unreadable.
     */
    private fun readMedia(context: Context, ref: String): Pair<String, ByteArray>? {
        return try {
            readMediaBytes(context, ref)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun readMediaBytes(context: Context, ref: String): Pair<String, ByteArray>? {
        MediaRef.asFile(ref)?.let { file ->
            if (com.messages.core.secret.LockedPduMedia.isProtected(file) || com.messages.core.media.PlainPduMedia.isPdu(file)) {
                val pdu = checkNotNull(if (com.messages.core.secret.LockedPduMedia.isProtected(file))
                    com.messages.core.secret.LockedPduMedia.read(context, file) else com.messages.core.media.PlainPduMedia.read(file)) {
                    "MMS PDU is missing or unreadable"
                }
                if (pdu.size >= MAX_MEDIA_FILE_BYTES) {
                    pdu.fill(0)
                    error("MMS PDU exceeds the backup media limit")
                }
                return file.name to pdu
            }
            if (com.messages.core.media.PlainMmsMedia.isBundle(file)) {
                val bundle = checkNotNull(com.messages.core.media.PlainMmsMedia.readPayload(file)) {
                    "MMS bundle is missing or unreadable"
                }
                if (bundle.size >= MAX_MEDIA_FILE_BYTES) {
                    bundle.fill(0)
                    error("MMS bundle exceeds the backup media limit")
                }
                return file.name to bundle
            }
            if (com.messages.core.secret.LockedMmsMedia.isProtected(file)) {
                val bundle = checkNotNull(com.messages.core.secret.LockedMmsMedia.readPayload(context, file)) {
                    "Protected MMS bundle is missing or unreadable"
                }
                if (bundle.size >= MAX_MEDIA_FILE_BYTES) {
                    bundle.fill(0)
                    error("Protected MMS bundle exceeds the backup media limit")
                }
                return file.name to bundle
            }
            if (com.messages.core.secret.LockedVoiceMedia.isLockedVoice(file)) {
                check(file.exists() && file.length() < MAX_MEDIA_FILE_BYTES) {
                    "Locked voice attachment is missing or too large"
                }
                val audio = checkNotNull(com.messages.core.secret.LockedVoiceMedia.read(context, file)) {
                    "Locked voice attachment could not be opened"
                }
                return file.name.removeSuffix(".lockedvoice") + ".m4a" to audio
            }
            if (!file.exists() || file.length() >= MAX_MEDIA_FILE_BYTES) return null
            return BoundedRead.readFile(file, MAX_MEDIA_FILE_BYTES.toInt())?.let { file.name to it }
        }
        val uri = runCatching { android.net.Uri.parse(ref) }.getOrNull() ?: return null
        val bytes = com.messages.core.io.BoundedRead
            .readUri(context, uri, MAX_MEDIA_FILE_BYTES.toInt()) ?: return null
        // Provider parts have no file name of their own; the part id keeps the
        // bundled entry unique alongside the message id prefix.
        return (uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "part") to bytes
    }

    private fun toBackupMessage(it: MessageEntity, mediaName: String?) = BackupMessage(
        it.address, it.body, it.timestamp, it.isOutgoing, it.read,
        it.category, it.dangerous, it.fraudWarning, it.protectedLabel,
        it.score, it.matchedPatternIds, it.matchedComboIds, it.explanations,
        it.starred, it.trashed, it.trashedAt,
        mediaFileName = mediaName,
        mediaMimeType = if (mediaName != null) it.mediaMimeType else null,
        isMms = it.mmsId != null || it.mmsTransactionId != null || it.mediaUri != null ||
            it.mediaMimeType == MMS_WITHOUT_PART,
    )

    private const val MMS_WITHOUT_PART = "application/vnd.wap.mms-message"

    private fun BackupMessage.restoredMime(uri: String?): String? = when {
        uri != null -> mediaMimeType
        isMms -> MMS_WITHOUT_PART
        else -> null
    }

    /**
     * Seal the locked space's content under its credential-derived KEK.
     * Locked chats are ALWAYS fully backed up (no spam-mode shaping — the
     * user manages that space from inside it). When this device itself holds
     * a still-locked restored envelope (restore → backup chain before the
     * code was ever entered), that envelope is carried forward verbatim so
     * the chain never drops locked data.
     */
    private suspend fun lockedEnvelope(
        context: Context, sealedRows: List<MessageEntity>, budget: RestoreBudget?,
        normalBytes: Long, normalCount: Int,
    ): ByteArray? {
        val db = MessageRepository.get(context).db
        // V2-6: locked rows are stored sealed under a key that lives in THIS
        // device's Keystore and travels nowhere. Writing that ciphertext into
        // the envelope would produce a snapshot no other device could ever
        // restore — and one this device could not restore either after a
        // Keystore wipe. Open here; the envelope's own credential-derived KEK
        // is what protects the payload in transit and at rest on Drive.
        val lockedRows = LockedContent.open(context, sealedRows)
        val lockedConvs = db.conversations().allConversations()
            .filter { it.space == Spaces.LOCKED }
            .let { LockedContent.open(context, it) }
        // V2-6b: a row that did not open (content key down) would ship as
        // device-bound ciphertext inside the envelope — restored anywhere, it
        // is unreadable forever, because the Keystore key does not travel.
        // Degrade exactly like the kek == null branch below: this snapshot
        // ships without locked chats; the next one after recovery carries them.
        // (Pending-grade rows open via the fallback key and export normally.)
        val unopenable = lockedRows.any { LockedContent.isSealed(it.body) } ||
            lockedConvs.any { LockedContent.isSealed(it.lastMessage) }
        val pending = SecretSpace.hasPendingRestore(context)
        if (budget != null && (pending || SecretSpace.pendingAuth(context) != null ||
                SecretSpace.pendingBlobFile(context).exists())) {
            if (!pending || SecretSpace.pendingAuth(context) == null || lockedRows.isNotEmpty() || lockedConvs.isNotEmpty()) {
                throw ExportLimitException(ExportFailureReason.LOCKED_CHATS_UNAVAILABLE, "Pending restore is incomplete")
            }
        }
        val kek = SecretSpace.kekOrNull(context)
        val saltK = SecretSpace.saltK(context)
        if (unopenable || kek == null || saltK == null ||
            (lockedRows.isEmpty() && lockedConvs.isEmpty())
        ) {
            if (budget != null && (lockedRows.isNotEmpty() || lockedConvs.isNotEmpty())) {
                throw ExportLimitException(
                    ExportFailureReason.LOCKED_CHATS_UNAVAILABLE,
                    "Unlock locked chats before making a backup",
                )
            }
            // Not set up (or nothing locked): pass through a pending envelope
            // if one exists. Degenerate corner: locked rows exist but the KEK
            // cache was lost (Keystore wipe) — we cannot encrypt without the
            // credential, so THIS snapshot ships without locked chats; the
            // next successful unlock re-caches the KEK (attempt() refreshes)
            // and the following snapshot carries them again. Never plaintext.
            return if (pending) {
                val blob = BoundedRead.readFile(SecretSpace.pendingBlobFile(context), budget?.maxExpandedBytes ?: Limits.MAX_JSON_CHARS)
                if (budget != null && (blob == null || runCatching { BackupCrypto.readHeader(blob) }.isFailure)) {
                    throw ExportLimitException(ExportFailureReason.LOCKED_CHATS_UNAVAILABLE, "Cannot preserve pending restore")
                }
                blob
            } else null
        }
        // R-12: bundle locked MMS attachments into the sub-envelope, under the
        // same per-file and total-size limits as normal media. They stay inside
        // the credential-encrypted payload — never in the outer plaintext map.
        val lockedMedia = LinkedHashMap<String, String>()
        val lockedMediaNames = HashMap<Long, String>()
        var lockedMediaBytes = normalBytes
        lockedRows.forEach { msg ->
            val ref = msg.mediaUri ?: return@forEach
            currentCoroutineContext().ensureActive()
            val part = readMedia(context, ref)
            if (part == null) {
                throw ExportLimitException(
                    ExportFailureReason.LOCKED_ATTACHMENT_UNAVAILABLE,
                    "A locked attachment is unavailable or too large to back up",
                )
            }
            val (fileName, bytes) = part
            if (budget != null && (lockedMediaBytes + bytes.size > budget.maxMediaBytes ||
                    (lockedMediaBytes + bytes.size) * 4 > budget.maxExpandedBytes * 3L ||
                    normalCount + lockedMedia.size >= Limits.MAX_MEDIA_FILES)
            ) {
                throw ExportLimitException(
                    ExportFailureReason.LOCKED_ATTACHMENTS_TOO_LARGE,
                    "The locked attachments are too large to restore on this device",
                )
            }
            if (lockedMediaBytes + bytes.size > Limits.MAX_MEDIA_BYTES) return@forEach
            if (normalCount + lockedMedia.size >= Limits.MAX_MEDIA_FILES) return@forEach
            val protectedVoice = MediaRef.asFile(ref)?.let {
                com.messages.core.secret.LockedVoiceMedia.isLockedVoice(it)
            } == true
            val name = "${msg.id}_$fileName" + if (protectedVoice) ".lockedvoice" else ""
            lockedMedia[name] = java.util.Base64.getEncoder().encodeToString(bytes)
            lockedMediaNames[msg.id] = name
            lockedMediaBytes += bytes.size
        }
        val payload = LockedPayload(
            messages = lockedRows.map { toBackupMessage(it, lockedMediaNames[it.id]) },
            conversationPrefs = lockedConvs.map {
                BackupConversationPrefs(it.address, it.pinned, it.archived, it.muted, locked = false)
            },
            lockedAddresses = lockedConvs.map { it.address },
            media = lockedMedia,
        )
        if (budget != null) validateLocked(payload, budget)
        val encodedPayload = encodeBounded(
            LockedPayload.serializer(), payload, budget?.maxExpandedBytes ?: Limits.MAX_JSON_CHARS,
            ExportFailureReason.LOCKED_CHATS_TOO_LARGE,
        )
        val dataKey = BackupCrypto.newDataKey()
        return try {
            BackupCrypto.seal(
                payloadJson = encodedPayload,
                dataKey = dataKey,
                wrappedKeys = listOf(
                    BackupCrypto.wrapWithKek(dataKey, kek, saltK, SecretSpace.iterations(context))
                ),
                createdAt = System.currentTimeMillis(),
                checkpointAt = System.currentTimeMillis(),
                deviceModel = android.os.Build.MODEL ?: "",
                messageCount = lockedRows.size,
            )
        } finally {
            dataKey.fill(0)
        }
    }

    /**
     * R-08 hostile-input bounds. A backup file is chosen by the user from
     * arbitrary storage (or fetched from Drive), so its declared contents are
     * untrusted. Everything is validated BEFORE any mutation begins — a restore
     * that fails validation must leave the device exactly as it was, rather than
     * partially applying settings and rows and then throwing.
     */
    internal object Limits {
        const val MAX_JSON_CHARS = 128 * 1024 * 1024
        const val MAX_MESSAGES = 500_000
        const val MAX_RULES = 5_000
        const val MAX_REPUTATIONS = 100_000
        const val MAX_CONVERSATION_PREFS = 100_000
        const val MAX_MEDIA_FILES = 20_000
        const val MAX_MEDIA_BYTES = 2L * 1024 * 1024 * 1024
        const val MAX_FIELD_CHARS = 100_000
        const val MAX_ADDRESS_CHARS = 512
        const val MAX_FILENAME_CHARS = 255

        /** V2-10: a MIME type is shown as text and used as an Intent type. */
        const val MAX_MIME_CHARS = 255

        /**
         * V2-10: scores are engine output, not free numbers. The widest the
         * engine produces is well inside this; the point is to refuse a value
         * that would overflow arithmetic downstream or render as nonsense.
         */
        val SCORE_RANGE = -10_000..10_000
        val REPUTATION_RANGE = -1_000_000..1_000_000
        const val MAX_MARK_COUNT = 1_000_000
    }

    /**
     * V2-10: the vocabularies a restored value must belong to.
     *
     * These are derived from the enums themselves rather than written out, so
     * adding a [Category] cannot leave the restore path silently rejecting it.
     */
    internal object Vocab {
        val CATEGORIES: Set<String> = Category.entries.mapTo(HashSet()) { it.name }
        val PROTECTED_LABELS: Set<String> = ProtectedLabel.entries.mapTo(HashSet()) { it.name }

        /** Mirrors [MessageRepository.currentSensitivity]'s three named presets. */
        val SENSITIVITIES: Set<String> = setOf("RELAXED", "DEFAULT", "STRICT")

        /** Mirrors [UserRuleEntity]'s documented kind/target vocabularies. */
        val RULE_KINDS: Set<String> = setOf("ALLOW", "BLOCK", "CUSTOM")
        val RULE_TARGETS: Set<String> = setOf("SENDER", "TEXT")

        /** RFC 2045 token grammar, loosely: `type/subtype` with optional params. */
        private val MIME = Regex("""^[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+(;.*)?$""")

        fun isMimeType(value: String): Boolean =
            value.length <= Limits.MAX_MIME_CHARS && MIME.matches(value)
    }

    /** Per-file media ceiling, shared by the normal and locked export paths. */
    private const val MAX_MEDIA_FILE_BYTES = 5L * 1024 * 1024

    /** Structured export-limit failure reasons so UI layers can map calm localized copy. */
    enum class ExportFailureReason {
        ATTACHMENT_UNAVAILABLE,
        ATTACHMENTS_TOO_LARGE,
        BACKUP_TOO_LARGE,
        LOCKED_CHATS_UNAVAILABLE,
        LOCKED_ATTACHMENT_UNAVAILABLE,
        LOCKED_ATTACHMENTS_TOO_LARGE,
        LOCKED_CHATS_TOO_LARGE,
    }

    /** Subclass of [IllegalStateException] so existing callers catching ISE keep working. */
    class ExportLimitException(
        val reason: ExportFailureReason,
        message: String,
    ) : IllegalStateException(message)

    /** Raised when a backup violates a structural bound (R-08). */
    class MalformedBackupException(message: String) : Exception(message)

    /**
     * Validate a decoded backup before it is allowed to change anything.
     *
     * Checks counts, per-field lengths, media sizes and filename safety. Media
     * filenames matter most: they are concatenated into a path under filesDir,
     * so a name containing a separator or `..` could otherwise escape the media
     * directory (path traversal).
     */
    internal fun validate(
        backup: BackupFile,
        budget: RestoreBudget = RestoreBudget.STRUCTURAL,
    ): Long {
        fun fail(reason: String): Nothing = throw MalformedBackupException(reason)

        if (backup.rules.size > Limits.MAX_RULES) fail("Backup declares too many rules")
        if (backup.reputations.size > Limits.MAX_REPUTATIONS) {
            fail("Backup declares too many senders")
        }

        // V2-10: settings restore straight into SharedPreferences and are read
        // back by name, so an unknown sensitivity would silently pin the engine
        // to DEFAULT for good.
        if (backup.sensitivity !in Vocab.SENSITIVITIES) {
            fail("Backup declares an unknown sensitivity: ${backup.sensitivity}")
        }
        if (backup.patternLibraryVersion < 0) fail("Backup declares a negative pattern version")
        if (backup.exportedAtMillis < 0) fail("Backup declares a negative export time")

        backup.rules.forEachIndexed { i, r -> validateRule(i, r) }

        backup.reputations.forEach { r ->
            if (r.address.isBlank()) fail("Sender reputation has an empty address")
            if (r.address.length > Limits.MAX_ADDRESS_CHARS) fail("Sender address is too long")
            if (r.score !in Limits.REPUTATION_RANGE) {
                fail("Sender reputation score is out of range: ${r.score}")
            }
            if (r.userMarkedSpamCount !in 0..Limits.MAX_MARK_COUNT ||
                r.userMarkedNotSpamCount !in 0..Limits.MAX_MARK_COUNT
            ) {
                fail("Sender reputation counts are out of range")
            }
        }

        backup.conversationPrefs.forEach { p ->
            if (p.address.length > Limits.MAX_ADDRESS_CHARS) {
                fail("Conversation preference address is too long")
            }
        }

        val mediaBytes = validateMessagesAndMedia(
            backup.messages, backup.media, backup.conversationPrefs.size, budget,
        )

        backup.importedPatternPack?.let { pack ->
            try {
                PatternMatcher.fromJson(pack, validate = true)
            } catch (e: Exception) {
                fail("Imported pattern pack is invalid")
            }
        }
        return mediaBytes
    }

    /**
     * V2-10: a restored rule must clear the SAME bar as one typed into
     * Settings — the restore path is simply another way for a rule to reach
     * intake, and it is the *easier* way to reach it, since a backup file can
     * be handed to the user wholesale.
     *
     * The regex screening deliberately mirrors `SettingsViewModel.addRule`: a
     * pattern that does not compile is fine (that is how a plain-text rule like
     * `+9198…` works — [MessageRepository.matchesRule] falls back to a literal
     * comparison); what is refused is one that DOES compile and can backtrack
     * pathologically. Getting this wrong in the restore direction would mean a
     * shared backup could poison every future classification.
     */
    private fun validateRule(index: Int, r: BackupRule) {
        fun fail(reason: String): Nothing =
            throw MalformedBackupException("Rule ${index + 1}: $reason")

        if (r.kind !in Vocab.RULE_KINDS) fail("unknown kind '${r.kind}'")
        if (r.target !in Vocab.RULE_TARGETS) fail("unknown target '${r.target}'")
        // Every rule carries a category, not only CUSTOM ones — the column is
        // non-null and MessageRepository.classify reads it back by name.
        if (r.category !in Vocab.CATEGORIES) fail("unknown category '${r.category}'")
        if (r.position < 0) fail("position is negative")
        if (r.pattern.isBlank()) fail("pattern is empty")
        if (r.pattern.length > SafeRegexPolicy.MAX_REGEX_LENGTH) {
            fail("pattern is longer than ${SafeRegexPolicy.MAX_REGEX_LENGTH} characters")
        }
        val compiles = runCatching { Regex(r.pattern) }.isSuccess
        if (compiles && !SafeRegexPolicy.accepts(r.pattern)) {
            val why = runCatching { SafeRegexPolicy.requireAccepted(r.pattern) }
                .exceptionOrNull()?.message ?: "pattern isn't allowed"
            fail(why)
        }
    }

    /**
     * V2-11: the bounds that every message/media bearing container must clear —
     * the outer [BackupFile] *and* the credential-encrypted [LockedPayload].
     *
     * Decryption authenticates a payload; it does not make it well-formed. The
     * locked payload used to be decoded and applied with none of these checks,
     * so a backup file the user restored could carry an unbounded locked
     * envelope — the outer file passed validation while the inner one walked
     * straight past every ceiling.
     */
    private fun validateMessagesAndMedia(
        messages: List<BackupMessage>,
        media: Map<String, String>,
        conversationPrefsCount: Int,
        budget: RestoreBudget,
    ): Long {
        fun fail(reason: String): Nothing = throw MalformedBackupException(reason)

        if (messages.size > Limits.MAX_MESSAGES) fail("Backup declares too many messages")
        if (conversationPrefsCount > Limits.MAX_CONVERSATION_PREFS) {
            fail("Backup declares too many conversation preferences")
        }
        if (media.size > Limits.MAX_MEDIA_FILES) fail("Backup declares too many media files")

        messages.forEach { m ->
            if (m.address.length > Limits.MAX_ADDRESS_CHARS) fail("Message address is too long")
            if (m.body.length > Limits.MAX_FIELD_CHARS) fail("Message body is too long")
            if (m.timestamp < 0) fail("Message timestamp is negative")
            m.mediaFileName?.let { if (!isSafeMediaName(it)) fail("Unsafe media file name") }

            // V2-10: the classification fields are engine vocabulary, and they
            // are read back by name — `Category.valueOf` on a restored value
            // used to throw at classify time, which the caller caught by
            // routing the message to Inbox. That turned one bad row in a
            // backup into a silent filtering outage, so the value is refused
            // here instead, while nothing has been written yet.
            if (m.category !in Vocab.CATEGORIES) fail("Unknown message category: ${m.category}")
            if (m.protectedLabel !in Vocab.PROTECTED_LABELS) {
                fail("Unknown protected label: ${m.protectedLabel}")
            }
            if (m.score !in Limits.SCORE_RANGE) fail("Message score is out of range: ${m.score}")
            if (m.matchedPatternIds.length > Limits.MAX_FIELD_CHARS ||
                m.matchedComboIds.length > Limits.MAX_FIELD_CHARS ||
                m.explanations.length > Limits.MAX_FIELD_CHARS
            ) {
                fail("Message explanation fields are too long")
            }
            m.trashedAt?.let { if (it < 0) fail("Message trash timestamp is negative") }
            // A MIME type reaches an Intent type and the attachment chip label,
            // so it must look like one rather than be arbitrary text.
            m.mediaMimeType?.let {
                if (!Vocab.isMimeType(it)) fail("Unsupported media type: $it")
            }
        }

        // Every reference now creates a separate file, including repeated names.
        val copies = messages.mapNotNull { it.mediaFileName }.groupingBy { it }.eachCount()
        if (copies.keys.any { it !in media }) fail("Backup references a missing attachment")
        if (copies.values.sum() > Limits.MAX_MEDIA_FILES) fail("Backup declares too many attachments")
        var totalMedia = 0L
        media.forEach { (name, b64) ->
            if (!isSafeMediaName(name)) fail("Unsafe media file name")
            // Base64 expands 4 chars → 3 bytes; check the declared size before
            // decoding so a huge blob is refused rather than allocated.
            val bytes = (b64.length + 3L) / 4L * 3L
            // V2-12: the aggregate ceiling alone permits ONE file that is the
            // whole aggregate, and that file is decoded in a single
            // allocation — so the per-file bound is the one that keeps
            // Base64.decode from being handed an arbitrary size.
            if (bytes > budget.maxMediaFileBytes) fail("Backup attachment '$name' is too large")
            val dataLength = b64.indexOf('=').let { if (it < 0) b64.length else it }
            val padding = b64.length - dataLength
            if (dataLength % 4 == 1 || padding > 2 || (padding > 0 && b64.length % 4 != 0) ||
                b64.indices.any { i ->
                    val c = b64[i]
                    if (i >= dataLength) c != '='
                    else c !in 'A'..'Z' && c !in 'a'..'z' && c !in '0'..'9' && c != '+' && c != '/'
                }
            ) fail("Invalid attachment encoding")
            totalMedia += bytes * (copies[name] ?: 1)
            if (totalMedia > budget.maxMediaBytes) {
                fail("Backup media exceeds what this device can store")
            }
        }
        return totalMedia
    }

    /** V2-11: same hostile-input bounds, applied to a decrypted locked payload. */
    internal fun validateLocked(
        payload: LockedPayload,
        budget: RestoreBudget = RestoreBudget.STRUCTURAL,
    ) {
        if (payload.lockedAddresses.size > Limits.MAX_CONVERSATION_PREFS) {
            throw MalformedBackupException("Backup declares too many locked conversations")
        }
        payload.lockedAddresses.forEach {
            if (it.length > Limits.MAX_ADDRESS_CHARS) {
                throw MalformedBackupException("Locked conversation address is too long")
            }
        }
        validateMessagesAndMedia(
            payload.messages, payload.media, payload.conversationPrefs.size, budget,
        )
    }

    /** No separators, no traversal, no hidden/empty names (R-08). */
    private fun isSafeMediaName(name: String): Boolean =
        name.isNotBlank() &&
            name.length <= Limits.MAX_FILENAME_CHARS &&
            !name.contains('/') &&
            !name.contains('\\') &&
            name != "." && name != ".." &&
            !name.startsWith(".")

    /**
     * V2-12: read backup text from [uri] without letting the file's own size
     * choose our allocation.
     *
     * The picker hands back a URI to arbitrary storage, and `readText()` on it
     * commits to whatever is there before anything has had a chance to object.
     * The declared length is a cheap first refusal; the streaming read is the
     * one that actually holds, since a provider may decline to declare one.
     *
     * Returns null when the file cannot be read at all; throws
     * [MalformedBackupException] when it is readable but too large, so the
     * caller can tell the user which of the two happened.
     */
    fun readBackupText(context: Context, uri: android.net.Uri): String? {
        val limit = RestoreBudget.forDevice(context)
        fun tooLarge(): Nothing = throw MalformedBackupException(
            "This backup is too large to restore on this device " +
                "(the limit here is about ${limit.jsonMegabytes()} MB of backup text)",
        )
        com.messages.core.io.BoundedRead.declaredSize(context.contentResolver, uri)?.let {
            // Bytes, against a character limit: backup JSON is ASCII, and a
            // file whose BYTES already exceed the limit cannot have fewer
            // characters than that.
            if (it > limit.maxJsonChars) tooLarge()
        }
        val stream = runCatching { context.contentResolver.openInputStream(uri) }
            .getOrNull() ?: return null
        return stream.bufferedReader().use { reader ->
            val out = StringBuilder()
            val buf = CharArray(64 * 1024)
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                if (out.length + n > limit.maxJsonChars) tooLarge()
                out.appendRange(buf, 0, n)
            }
            out.toString()
        }
    }

    suspend fun import(context: Context, text: String): Result<ImportStats> =
        importMutex.withLock { importSerial(context, text) }

    private suspend fun importSerial(context: Context, text: String): Result<ImportStats> =
        withContext(Dispatchers.IO) {
            runCatching {
                // V2-12: the structural ceiling is a multiple of what any
                // phone's heap holds, so it never fired before the OOM did.
                // The bound that decides is the device's.
                val budget = RestoreBudget.forDevice(context)
                if (text.length > budget.maxJsonChars) {
                    throw MalformedBackupException(
                        "This backup is too large to restore on this device " +
                            "(the limit here is about ${budget.jsonMegabytes()} MB of backup text)",
                    )
                }
                val backup = json.decodeFromString(BackupFile.serializer(), text)
                require(backup.formatVersion <= FORMAT_VERSION) {
                    "Backup was made by a newer app version"
                }
                // R-08: validate the WHOLE file before the first mutation.
                // V2-12: including whether its media fits this device's disk.
                val normalMediaBytes = validate(backup, budget)
                val lockedBlob = backup.lockedEnvelope?.let { encoded ->
                    val bytes = try {
                        java.util.Base64.getDecoder().decode(encoded).also { BackupCrypto.readHeader(it) }
                    } catch (_: Exception) {
                        throw MalformedBackupException("Invalid locked backup")
                    }
                    if (backup.lockedAuth?.let(SecretSpace.PendingAuth::parse) == null) {
                        throw MalformedBackupException("Missing locked backup authentication")
                    }
                    if (SecretSpace.hasPendingRestore(context)) {
                        val pending = BoundedRead.readFile(SecretSpace.pendingBlobFile(context), budget.maxExpandedBytes)
                        if (pending == null || !pending.contentEquals(bytes) ||
                            SecretSpace.pendingAuth(context)?.serialize() != backup.lockedAuth
                        ) throw MalformedBackupException("Finish the pending locked restore first")
                    }
                    bytes
                }
                // Check the combined disk allocation before the first mutation.
                val opened = if (lockedBlob != null && LockedContent.available(context)) {
                    SecretSpace.kekOrNull(context)?.let { kek ->
                        runCatching {
                            BackupCrypto.open(
                                lockedBlob, BackupCrypto.unwrapWithKek(BackupCrypto.readHeader(lockedBlob), kek),
                                maxExpanded = budget.maxExpandedBytes,
                            )
                        }.getOrNull()
                    }
                } else null
                // An existing lock always wins at unlock. A pending envelope for another lock
                // would otherwise be unreachable and prevent all subsequent locked restores.
                val lockedConflict = lockedBlob != null && opened == null && SecretSpace.isSetUp(context) &&
                    SecretSpace.authForBackup(context)?.serialize() != backup.lockedAuth
                if (opened != null) {
                    validateLocked(json.decodeFromString(LockedPayload.serializer(), opened), budget.afterMedia(normalMediaBytes))
                }
                val repo = MessageRepository.get(context)
                val db = repo.db

                // V2-27: a restore touches four stores that cannot share one
                // transaction — SharedPreferences, the Room index, the
                // Telephony provider, and files on disk. A failure partway used
                // to leave all four in whatever state it got to, with no way
                // back. There is now an explicit recovery boundary: settings
                // are snapshotted, and provider rows and media files written
                // during this attempt are recorded so they can be undone.
                val undo = RestoreUndo(context)
                try {
                // Rules: replace-by-content dedupe (same kind+pattern+target).
                val existingRules = db.userRules().all().mapTo(hashSetOf()) {
                    Triple(it.kind, it.target, it.pattern)
                }
                var rulesRestored = 0
                backup.rules.forEach { r ->
                    if (existingRules.add(Triple(r.kind, r.target, r.pattern))) {
                        db.userRules().insert(
                            UserRuleEntity(
                                position = r.position, kind = r.kind, target = r.target,
                                pattern = r.pattern, category = r.category,
                            )
                        )
                        rulesRestored++
                    }
                }

                // Reputations: merge, keeping whichever signal is stronger.
                var reputationsRestored = 0
                backup.reputations.forEach { r ->
                    val existing = db.reputation().forSender(r.address)
                    if (existing == null) {
                        db.reputation().upsert(
                            SenderReputationEntity(
                                address = r.address, score = r.score,
                                userMarkedSpamCount = r.userMarkedSpamCount,
                                userMarkedNotSpamCount = r.userMarkedNotSpamCount,
                            )
                        )
                        reputationsRestored++
                    }
                }

                // Messages: skip anything already present (address+time+direction+body).
                // V2-6: opened before keying — see importLockedPayload.
                val existingKeys = restoreKeys(context, LockedContent.open(context, db.messages().allMessages()), backup.messages)
                val (restored, skipped) = restoreRows(
                    existingKeys, backup.messages, backup.media, java.io.File(context.filesDir, "mms_media"),
                    db.messages()::hasMediaReference, undo::rowCommitted,
                    mediaWriter = { _, name, encoded -> restoreProtectedMedia(context, name, encoded, locked = false) },
                ) { m, mediaUri ->
                    val threadId = repo.threadIdFor(m.address)
                    // Best-effort provider write (needs default-SMS role); the
                    // index row below keeps the message either way. Trash items
                    // (§6.4) stay OUT of the provider — they were deleted from
                    // it on this or the source device; only the index row with
                    // its purge clock is restored.
                    val smsId = if (m.trashed || m.isMms || mediaUri != null || m.body.isEmpty()) null else try {
                        val type = if (m.isOutgoing) Telephony.Sms.MESSAGE_TYPE_SENT
                        else Telephony.Sms.MESSAGE_TYPE_INBOX
                        val existingId = findExistingProviderSmsId(context, m.address, m.timestamp, type, m.body)
                        if (existingId != null) {
                            if (db.messages().bySmsId(existingId) != null) return@restoreRows ALREADY_INDEXED
                            existingId
                        } else if (Telephony.Sms.getDefaultSmsPackage(context) != context.packageName) {
                            null
                        } else {
                            val uri = if (m.isOutgoing) Telephony.Sms.Sent.CONTENT_URI
                            else Telephony.Sms.Inbox.CONTENT_URI
                            val inserted = context.contentResolver.insert(
                                uri,
                                ContentValues().apply {
                                    put(Telephony.Sms.ADDRESS, m.address)
                                    put(Telephony.Sms.BODY, m.body)
                                    put(Telephony.Sms.DATE, m.timestamp)
                                    put(Telephony.Sms.READ, if (m.read) 1 else 0)
                                    put(Telephony.Sms.THREAD_ID, threadId)
                                    put(Telephony.Sms.TYPE, type)
                                },
                            )
                            // Android returns content://sms/0 as a dummy URI when we
                            // lack the default-SMS role. Treating 0 as a real row ID
                            // trips the unique smsId index on the second restored
                            // message ("Restore conflict") and records a bogus undo.
                            val id = inserted?.lastPathSegment?.toLongOrNull()?.takeIf { it > 0L }
                            // V2-27: remember it so a later failure can roll it back.
                            if (id != null) undo.recordProviderRow(inserted)
                            id
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A provider failure is not a negative lookup. Keep the message in Room.
                        null
                    }
                    val insertedId = db.messages().insert(
                        MessageEntity(
                            smsId = smsId,
                            threadId = threadId,
                            address = m.address,
                            body = m.body,
                            normalizedBody = repo.normalizedOf(m.body),
                            timestamp = m.timestamp,
                            isOutgoing = m.isOutgoing,
                            read = m.read,
                            category = m.category,
                            dangerous = m.dangerous,
                            fraudWarning = m.fraudWarning,
                            protectedLabel = m.protectedLabel,
                            score = m.score,
                            matchedPatternIds = m.matchedPatternIds,
                            matchedComboIds = m.matchedComboIds,
                            explanations = m.explanations,
                            starred = m.starred,
                            trashed = m.trashed,
                            trashedAt = m.trashedAt,
                            mediaUri = mediaUri,
                            mediaMimeType = m.restoredMime(mediaUri),
                            sendStatus = if (m.isOutgoing) "SENT" else "NONE",
                        )
                    )
                    if (insertedId == -1L && smsId != null && db.messages().bySmsId(smsId) != null) {
                        ALREADY_INDEXED
                    } else insertedId
                }

                rebuildConversations(context, repo)
                val normalByAddress = db.conversations().allConversations()
                    .filter { it.space == Spaces.NORMAL }.asReversed().associateBy { it.address }
                backup.conversationPrefs.forEach { p ->
                    val conv = normalByAddress[p.address]
                        ?: return@forEach
                    db.conversations().upsert(
                        conv.copy(
                            pinned = p.pinned, archived = p.archived,
                            muted = p.muted, locked = p.locked,
                        )
                    )
                }

                // Secret locked space: try the local KEK first (same credential
                // as this device) — otherwise the envelope waits, opaque, for
                // the user to enter the original secret code.
                var lockedRestored = 0
                var lockedPending = false
                if (lockedBlob != null && !lockedConflict) {
                    if (opened != null) {
                        lockedRestored = importLockedSerial(context, opened)
                    } else {
                        val auth = backup.lockedAuth?.let(SecretSpace.PendingAuth::parse)
                        if (auth != null) {
                            SecretSpace.storePendingRestore(context, lockedBlob, auth)
                            lockedPending = true
                        }
                    }
                }

                // Merge only missing settings. In particular, an older archive must
                // never re-enable OTP deletion or undo a user's privacy choice.
                undo.snapshotSettings()
                val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                if (!prefs.contains("sensitivity")) repo.setSensitivity(backup.sensitivity)
                prefs.edit().apply {
                    if (!prefs.contains("otp_auto_delete")) putBoolean("otp_auto_delete", backup.otpAutoDelete)
                    if (!prefs.contains("hide_previews")) putBoolean("hide_previews", backup.hidePreviews)
                }.apply()
                if (backup.importedPatternPack != null && !java.io.File(context.filesDir, "patterns_imported.json").exists()) {
                    repo.importPatternPack(backup.importedPatternPack).getOrThrow()
                }
                OtpCleanup.ensureScheduled(context)
                ImportStats(restored, skipped, rulesRestored, reputationsRestored, lockedRestored, lockedPending, lockedConflict)

                } catch (t: Throwable) {
                    // V2-27: undo only the unfinished row outside the index —
                    // provider rows and media files — and put settings back.
                    // Index rows inserted so far are left in place on purpose:
                    // they are content-deduped, so re-running the restore
                    // converges rather than duplicating, and deleting real
                    // messages during error handling is the more dangerous move.
                    withContext(NonCancellable) { undo.rollback(repo) }
                    throw t
                }
            }
        }

    /**
     * Reuses an existing Telephony SMS `_id` matching (address, date, type) and
     * exact Kotlin [body] equality so restoring onto a device that already holds
     * the message neither duplicates system rows nor leaves `smsId = null` to
     * collide later during Backfill. Returns null if absent or unreadable.
     */
    private const val ALREADY_INDEXED = Long.MIN_VALUE

    // Normalize visual separators only. Never collapse short codes, alphanumeric senders,
    // international prefixes or group recipients into a single phone number.
    internal fun restoreAddress(address: String): String {
        val compact = address.filterNot { it in " ()-." }
        return if (compact.removePrefix("+").let { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }) {
            compact
        } else address
    }

    internal fun findExistingProviderSmsId(
        context: Context,
        address: String,
        timestamp: Long,
        type: Int,
        body: String,
    ): Long? {
        val target = restoreAddress(address)
        val cursor = context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.ADDRESS),
            "${Telephony.Sms.DATE} = ? AND ${Telephony.Sms.TYPE} = ?",
            arrayOf(timestamp.toString(), type.toString()),
            null,
        ) ?: throw java.io.IOException("SMS lookup unavailable")
        return cursor.use { c ->
            var match: Long? = null
            while (c.moveToNext()) {
                val id = c.getLong(0).takeIf { it > 0L } ?: continue
                if (c.getString(1).orEmpty() != body || restoreAddress(c.getString(2) ?: continue) != target) continue
                // A deterministic choice for duplicates. Never create another provider copy.
                match = minOf(match ?: id, id)
            }
            match
        }
    }

    /**
     * V2-27: recovery boundary for [import].
     *
     * A restore writes to four stores and only one of them (Room) has
     * transactions. This records the side effects that a failure would
     * otherwise leave stranded — Telephony rows visible to every other SMS app,
     * media files occupying disk with nothing referencing them — and puts the
     * settings snapshot back. Every rollback step is individually guarded: a
     * rollback that throws would mask the original failure, which is the more
     * useful error to surface.
     */
    private class RestoreUndo(private val context: Context) {
        private val providerRows = mutableListOf<android.net.Uri>()
        private var settings: Triple<String?, Boolean?, Boolean?>? = null

        fun snapshotSettings() {
            val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            settings = Triple(
                prefs.getString("sensitivity", null),
                prefs.getBoolean("otp_auto_delete", false).takeIf { prefs.contains("otp_auto_delete") },
                prefs.getBoolean("hide_previews", false).takeIf { prefs.contains("hide_previews") },
            )
        }

        fun recordProviderRow(uri: android.net.Uri) {
            providerRows += uri
        }

        fun rowCommitted() {
            providerRows.clear()
        }

        suspend fun rollback(repo: MessageRepository) {
            providerRows.forEach { uri ->
                runCatching {
                    val id = uri.lastPathSegment?.toLongOrNull() ?: return@runCatching
                    if (repo.db.messages().bySmsId(id) == null) context.contentResolver.delete(uri, null, null)
                }
            }
            settings?.let { (sensitivity, otpAutoDelete, hidePreviews) ->
                runCatching {
                    context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
                        .apply {
                            if (sensitivity == null) remove("sensitivity")
                            else putString("sensitivity", sensitivity)
                            if (otpAutoDelete == null) remove("otp_auto_delete")
                            else putBoolean("otp_auto_delete", otpAutoDelete)
                            if (hidePreviews == null) remove("hide_previews")
                            else putBoolean("hide_previews", hidePreviews)
                        }
                        .apply()
                    repo.refreshSensitivity()
                }
            }
        }
    }

    /**
     * Import an opened locked payload into the LOCKED space. Additive +
     * idempotent like the normal path; the dedupe key set spans BOTH spaces so
     * a message never duplicates across them.
     *
     * V2-6: unlike the normal path, **no Telephony row is written** and the
     * body is sealed before it is stored. Restoring a locked chat used to
     * re-publish its text into shared storage, which meant a restore quietly
     * reversed the protection a lock is for.
     */
    suspend fun importLockedPayload(context: Context, payloadJson: String): Int =
        importMutex.withLock { importLockedSerial(context, payloadJson) }

    private suspend fun importLockedSerial(context: Context, payloadJson: String): Int =
        withContext(Dispatchers.IO) {
            // V2-6b: hard backstop — restoring locked rows is a user-initiated
            // locked write; sealing an entire space at the degraded pending
            // grade on a restore path would silently downgrade its protection.
            if (!LockedContent.available(context)) throw LockedWriteBlockedException()
            // V2-11: bound the payload BEFORE decoding it and again before
            // applying it. Being inside an authenticated envelope proves who
            // wrote it, not that it is sane — and a restored backup can be one
            // the user obtained from anywhere.
            val budget = RestoreBudget.forDevice(context)
            if (payloadJson.length > budget.maxJsonChars) {
                throw MalformedBackupException(
                    "The locked part of this backup is too large to restore on this device",
                )
            }
            val payload = json.decodeFromString(LockedPayload.serializer(), payloadJson)
            validateLocked(payload, budget)
            val repo = MessageRepository.get(context)
            val db = repo.db
            // V2-6: opened before keying. The dedupe key includes the body, and
            // a sealed locked body would never match the incoming plaintext —
            // so re-importing the same backup would duplicate every locked row,
            // and cross-space dedupe would stop working.
            val existingKeys = restoreKeys(context, LockedContent.open(context, db.messages().allMessages()), payload.messages)
            val (restored, _) = restoreRows(
                existingKeys, payload.messages, payload.media, java.io.File(context.filesDir, "mms_media"),
                db.messages()::hasMediaReference,
                mediaWriter = { _, name, encoded -> restoreProtectedMedia(context, name, encoded, locked = true) },
            ) { m, mediaUri ->
                val threadId = repo.threadIdFor(m.address)
                // V2-6: NO provider row. This used to write the restored locked
                // body into Telephony "best-effort exactly like the normal
                // path", which handed every restored locked message straight
                // back to any app holding the SMS role — undoing on restore the
                // exact exposure the locked space now closes on receive. A
                // locked message has no smsId by construction; the cost is that
                // it is invisible to other SMS apps and does not survive a
                // switch away from this app, which is what locking now means.
                val smsId: Long? = null
                db.messages().insert(
                    // V2-6: sealed on the way in — this is the one insert path
                    // that bypasses MessageRepository's sealing helpers.
                    LockedContent.seal(context, MessageEntity(
                        smsId = smsId,
                        threadId = threadId,
                        address = m.address,
                        body = m.body,
                        normalizedBody = repo.normalizedOf(m.body),
                        timestamp = m.timestamp,
                        isOutgoing = m.isOutgoing,
                        read = m.read,
                        category = m.category,
                        dangerous = m.dangerous,
                        fraudWarning = m.fraudWarning,
                        protectedLabel = m.protectedLabel,
                        score = m.score,
                        matchedPatternIds = m.matchedPatternIds,
                        matchedComboIds = m.matchedComboIds,
                        explanations = m.explanations,
                        starred = m.starred,
                        trashed = m.trashed,
                        trashedAt = m.trashedAt,
                        mediaUri = mediaUri,
                        mediaMimeType = m.restoredMime(mediaUri),
                        sendStatus = if (m.isOutgoing) "SENT" else "NONE",
                        space = Spaces.LOCKED,
                    ))
                )
            }

            rebuildConversations(context, repo)
            // Routing rows: every locked address gets its LOCKED conversation
            // even when it held no messages yet ("New locked chat").
            payload.lockedAddresses.forEach { address ->
                val threadId = repo.threadIdFor(address)
                if (db.conversations().byThreadId(threadId, Spaces.LOCKED) == null) {
                    db.conversations().upsert(
                        ConversationEntity(
                            threadId = threadId,
                            address = address,
                            contactName = repo.lookupContactName(address),
                            lastTimestamp = System.currentTimeMillis(),
                            space = Spaces.LOCKED,
                        )
                    )
                }
            }
            val lockedByAddress = db.conversations().allConversations()
                .filter { it.space == Spaces.LOCKED }.asReversed().associateBy { it.address }
            payload.conversationPrefs.forEach { p ->
                val conv = lockedByAddress[p.address]
                    ?: return@forEach
                db.conversations().upsert(conv.copy(pinned = p.pinned, muted = p.muted))
            }
            restored
        }

    /**
     * Called after the user's first successful credential entry when a
     * restored envelope is pending: opens it with the freshly-cached KEK and
     * places the locked chats. Returns the restored count, or null when the
     * envelope could not be opened (corrupt / mismatched).
     */
    suspend fun completeLockedRestore(context: Context): Int? = withContext(Dispatchers.IO) {
        if (!SecretSpace.hasPendingRestore(context)) return@withContext null
        // V2-6b: without the content key the payload cannot be sealed for
        // storage. Return null WITHOUT clearing the pending envelope — the
        // next successful unlock after Keystore recovery retries it.
        if (!LockedContent.available(context)) return@withContext null
        val kek = SecretSpace.kekOrNull(context) ?: return@withContext null
        val budget = RestoreBudget.forDevice(context)
        // V2-12: the pending envelope came in from a backup file, so its size
        // is no more trustworthy here than it was on the way in.
        val blob = com.messages.core.io.BoundedRead
            .readFile(SecretSpace.pendingBlobFile(context), budget.maxExpandedBytes)
            ?: return@withContext null
        val opened = runCatching {
            BackupCrypto.open(
                blob,
                BackupCrypto.unwrapWithKek(BackupCrypto.readHeader(blob), kek),
                maxExpanded = budget.maxExpandedBytes,
            )
        }.getOrNull() ?: return@withContext null
        val restored = importLockedPayload(context, opened)
        SecretSpace.clearPendingRestore(context)
        restored
    }

    /**
     * §6 dedupe key: address + timestamp + direction + body digest.
     *
     * R-11: this used Java's [String.hashCode], a 32-bit non-cryptographic hash
     * with trivial collisions ("Aa" and "BB" hash identically). Two different
     * messages to the same address in the same millisecond in the same direction
     * would collide, and restore would SILENTLY DROP the second — counting it as
     * a duplicate. A SHA-256 digest of the body removes any realistic collision.
     *
     * Truncated to 128 bits: still collision-free for this purpose, and it halves
     * the in-memory key-set footprint on large restores. The key is derived at
     * runtime and never persisted, so changing it needs no migration.
     */
    internal fun messageKey(address: String, timestamp: Long, isOutgoing: Boolean, body: String) =
        "${restoreAddress(address)}|$timestamp|$isOutgoing|${bodyDigest(body)}"

    internal fun attachmentKey(base: String, bytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return base + "|" + java.util.Base64.getEncoder().encodeToString(digest)
    }

    // Provider MMS timestamps can have only second precision. Distinguish different pictures
    // with the same caption, reading existing files only for possible matches in this import.
    private suspend fun restoreKeys(
        context: Context, current: List<MessageEntity>, incoming: List<BackupMessage>,
    ): MutableSet<String> {
        val candidates = incoming.filter { it.mediaFileName != null }.mapTo(hashSetOf()) {
            messageKey(it.address, it.timestamp, it.isOutgoing, it.body)
        }
        val keys = hashSetOf<String>()
        for (row in current) {
            val base = messageKey(row.address, row.timestamp, row.isOutgoing, row.body)
            val ref = row.mediaUri
            if (ref != null && base in candidates) {
                currentCoroutineContext().ensureActive()
                val bytes = readMedia(context, ref)?.second
                if (bytes != null) {
                    keys.add(attachmentKey(base, bytes))
                    keys.add("$base|mms")
                    continue
                }
            }
            keys.add(if (ref != null || row.mmsId != null || row.mmsTransactionId != null ||
                row.mediaMimeType == MMS_WITHOUT_PART) "$base|mms" else base)
        }
        return keys
    }

    private fun bodyDigest(body: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(body.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(32)
        for (i in 0 until 16) sb.append("%02x".format(digest[i]))
        return sb.toString()
    }

    /**
     * Pure restore-idempotency core (JVM-testable): given the keys of every
     * message already on the device, split [incoming] into the messages to
     * insert and the count skipped as duplicates. Also dedupes within the
     * backup itself. A second import of the same backup yields zero inserts.
     */
    internal fun dedupeForImport(
        existingKeys: MutableSet<String>,
        incoming: List<BackupMessage>,
        media: Map<String, String> = emptyMap(),
    ): Pair<List<BackupMessage>, Int> {
        val toInsert = ArrayList<BackupMessage>(incoming.size)
        var skipped = 0
        incoming.forEach { m ->
            val base = messageKey(m.address, m.timestamp, m.isOutgoing, m.body)
            val key = when {
                m.mediaFileName != null ->
                    attachmentKey(base, java.util.Base64.getDecoder().decode(media.getValue(m.mediaFileName)))
                m.isMms -> "$base|mms"
                else -> base
            }
            if (existingKeys.add(key)) {
                toInsert.add(m)
            } else {
                skipped++
            }
        }
        return toInsert to skipped
    }

    private fun restoreProtectedMedia(context: Context, name: String, encoded: String, locked: Boolean): String {
        if (name.endsWith(".lockedvoice") || name.endsWith(".lockedmms") || name.endsWith(".mmsbundle") ||
            name.endsWith(".lockedpdu") || name.endsWith(".normalpdu")) {
            val bytes = java.util.Base64.getDecoder().decode(encoded)
            try {
                val file = when {
                    (name.endsWith(".lockedpdu") || name.endsWith(".normalpdu")) && locked ->
                        com.messages.core.secret.LockedPduMedia.write(context, bytes, allowPending = false)
                    name.endsWith(".lockedpdu") || name.endsWith(".normalpdu") ->
                        com.messages.core.media.PlainPduMedia.write(context, bytes)
                    name.endsWith(".lockedvoice") && locked -> com.messages.core.secret.LockedVoiceMedia.write(context, bytes)
                    name.endsWith(".lockedvoice") -> RestoredMedia.write(
                        java.io.File(context.filesDir, "mms_media"), "voice.m4a", encoded,
                    )
                    locked -> com.messages.core.secret.LockedMmsMedia.writePayload(context, bytes)
                    else -> com.messages.core.media.PlainMmsMedia.writePayload(context, bytes)
                }
                return checkNotNull(file) { "MMS attachment could not be restored" }.absolutePath
            } finally { bytes.fill(0) }
        }
        return RestoredMedia.write(java.io.File(context.filesDir, "mms_media"), name, encoded).absolutePath
    }

    /** Shared by normal and locked imports. The database, not an attempt counter,
     * determines what a retry skips. Only the current row can require cleanup.
     */
    internal suspend fun restoreRows(
        existingKeys: MutableSet<String>,
        incoming: List<BackupMessage>,
        media: Map<String, String>,
        directory: java.io.File,
        referenced: suspend (String) -> Boolean,
        committed: () -> Unit = {},
        mediaWriter: ((BackupMessage, String, String) -> String)? = null,
        insert: suspend (BackupMessage, String?) -> Long,
    ): Pair<Int, Int> {
        val (rows, skipped) = dedupeForImport(existingKeys, incoming, media)
        var alreadyIndexed = 0
        for (row in rows) {
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                val path = row.mediaFileName?.let { name ->
                    val encoded = media.getValue(name)
                    mediaWriter?.invoke(row, name, encoded)
                        ?: RestoredMedia.write(directory, name, encoded).absolutePath
                }
                try {
                    val id = insert(row, path)
                    check(id != -1L) { "Restore conflict" }
                    if (id == ALREADY_INDEXED) {
                        check(path == null)
                        alreadyIndexed++
                    }
                    committed()
                } catch (failure: Throwable) {
                    // An exception can arrive after a successful commit.
                    MediaRef.deleteIfUnreferenced(path, referenced)
                    throw failure
                }
            }
        }
        return (rows.size - alreadyIndexed) to (skipped + alreadyIndexed)
    }

    private suspend fun rebuildConversations(context: Context, repo: MessageRepository) {
        val db = repo.db
        // Space-aware: a thread can have one row per space (New locked chat).
        // V2-6: opened first. `lastMessage` below is taken from `latest.body`,
        // and a locked body is sealed under the "body" AAD while the preview
        // column is sealed under "lastMessage" — copying the ciphertext across
        // would produce a preview that can never be opened. Open here and let
        // the seal() on the way out re-seal it under the right label.
        val latestByThreadSpace = LockedContent.open(context, db.messages().allMessages())
            .filter { !it.trashed } // trash never resurfaces a conversation (§6.4)
            .groupBy { it.threadId to it.space }
            .mapValues { (_, msgs) -> msgs.maxBy { it.timestamp } }
        latestByThreadSpace.forEach { (key, latest) ->
            val (threadId, space) = key
            val existing = db.conversations().byThreadId(threadId, space)
            if (existing == null || latest.timestamp > existing.lastTimestamp) {
                db.conversations().upsert(
                    LockedContent.seal(context, ConversationEntity(
                        id = existing?.id ?: 0,
                        threadId = threadId,
                        address = existing?.address ?: latest.address,
                        contactName = existing?.contactName
                            ?: repo.lookupContactName(latest.address),
                        lastMessage = latest.body,
                        lastTimestamp = latest.timestamp,
                        unreadCount = existing?.unreadCount ?: 0,
                        category = existing?.category ?: latest.category,
                        pinned = existing?.pinned ?: false,
                        archived = existing?.archived ?: false,
                        muted = existing?.muted ?: false,
                        locked = existing?.locked ?: false,
                        preferredSubId = existing?.preferredSubId,
                        space = space,
                    ))
                )
            }
        }
    }
}
