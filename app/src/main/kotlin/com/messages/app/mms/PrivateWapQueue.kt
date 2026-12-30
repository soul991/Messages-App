package com.messages.app.mms

import android.content.Context
import android.util.AtomicFile
import com.messages.core.mms.MmsPduParser
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/** App-private notification staging. */
internal class PrivateWapQueue(context: Context) {
    data class Entry(val token: String, val pdu: ByteArray, val duringReset: Boolean, val resetKept: Boolean,
        val downloadToken: String?, val downloadCreatedAt: Long?, val subId: Int? = null)
    private val directory = File(context.filesDir, "mms_incoming_notifications")

    /** Staging never deletes an earlier notification; the caller retains its input bytes. */
    fun stage(pdu: ByteArray, duringReset: Boolean, subId: Int? = null): String? = synchronized(lock) {
        if (pdu.isEmpty() || pdu.size > MmsPduParser.MAX_PDU_BYTES) return@synchronized null
        if (subId != null && (subId < 0 || subId == Int.MAX_VALUE)) return@synchronized null
        val token = MmsResetTombstones.digest(pdu)
        val target = file(token) ?: return@synchronized null
        if (!directory.isDirectory && !directory.mkdirs()) return@synchronized null
        if (File(target.path + ".new").exists()) return@synchronized null
        val atomic = AtomicFile(target)
        val existing = read(token)
        if (existing == null && (target.exists() || File(target.path + ".bak").exists())) return@synchronized null
        if (existing != null) {
            val same = existing.pdu.contentEquals(pdu)
            val needsResetMarker = duringReset && !existing.duringReset
            val needsSubMarker = subId != null && existing.subId == null
            existing.pdu.fill(0)
            if (!same) return@synchronized null
            if (needsResetMarker) {
                try {
                    java.io.FileOutputStream(File(target.path + ".reset")).use { marker ->
                        marker.write(1)
                        marker.fd.sync()
                    }
                } catch (_: Exception) { return@synchronized null }
            }
            if (needsSubMarker && !writeSubId(target, subId!!)) return@synchronized null
            return@synchronized token
        }
        var output: java.io.FileOutputStream? = null
        try {
            output = atomic.startWrite()
            val data = DataOutputStream(output)
            data.writeInt(VERSION)
            data.writeBoolean(duringReset)
            data.writeInt(pdu.size)
            data.write(pdu)
            data.write(checksum(pdu, duringReset))
            data.flush()
            atomic.finishWrite(output)
            output = null
            if (subId != null && !writeSubId(target, subId)) return@synchronized null
            val saved = read(token) ?: return@synchronized null
            val verified = saved.duringReset == duringReset && saved.pdu.contentEquals(pdu) && saved.subId == subId
            saved.pdu.fill(0)
            token.takeIf { verified }
        } catch (_: Exception) {
            output?.let { atomic.failWrite(it) }
            null
        }
    }

    private fun writeSubId(target: File, subId: Int): Boolean {
        val marker = File(target.path + ".sub")
        val atomic = AtomicFile(marker)
        if (File(marker.path + ".new").exists() || File(marker.path + ".bak").exists()) return false
        var output: java.io.FileOutputStream? = null
        return try {
            output = atomic.startWrite()
            output.write(subId.toString().toByteArray(Charsets.US_ASCII))
            atomic.finishWrite(output)
            output = null
            readSubId(target) == subId
        } catch (_: Exception) {
            output?.let { atomic.failWrite(it) }
            false
        }
    }

    private fun readSubId(target: File): Int? {
        val marker = File(target.path + ".sub")
        if (!marker.exists()) return null
        if (!marker.isFile || marker.length() !in 1L..10L) return INVALID_SUB_ID
        val text = marker.readText(Charsets.US_ASCII)
        if (!text.matches(Regex("[0-9]+"))) return INVALID_SUB_ID
        val parsed = text.toIntOrNull() ?: return INVALID_SUB_ID
        return if (parsed in 0 until Int.MAX_VALUE) parsed else INVALID_SUB_ID
    }

    /** Caller owns and clears the returned PDU bytes. */
    fun read(token: String): Entry? = synchronized(lock) {
        val target = file(token) ?: return@synchronized null
        if (listOf(".new", ".keep.new", ".keep.bak", ".sub.new", ".sub.bak").any { File(target.path + it).exists() }) return@synchronized null
        try {
            AtomicFile(target).openRead().use { input ->
                val data = DataInputStream(input)
                if (data.readInt() != VERSION) return@synchronized null
                val baseDuringReset = data.readBoolean()
                val length = data.readInt()
                if (length <= 0 || length > MmsPduParser.MAX_PDU_BYTES) return@synchronized null
                val pdu = ByteArray(length)
                try {
                    data.readFully(pdu)
                    val storedChecksum = ByteArray(32)
                    data.readFully(storedChecksum)
                    if (data.read() != -1 || MmsResetTombstones.digest(pdu) != token ||
                        !MessageDigest.isEqual(storedChecksum, checksum(pdu, baseDuringReset))) {
                        pdu.fill(0)
                        return@synchronized null
                    }
                    val link = File(target.path + ".link")
                    val linkParts = if (link.exists()) {
                        if (!link.isFile || link.length() !in 32L..53L) { pdu.fill(0); return@synchronized null }
                        val parts = link.readText(Charsets.US_ASCII).split(':')
                        if (parts.size !in 1..2 || !parts[0].matches(Regex("[a-f0-9]{32}")) ||
                            (parts.size == 2 && (parts[1].toLongOrNull() == null || parts[1].toLong() < 0))) {
                            pdu.fill(0); return@synchronized null
                        }
                        parts
                    } else null
                    val downloadToken = linkParts?.first()
                    val downloadCreatedAt = linkParts?.getOrNull(1)?.toLong()
                    val keep = File(target.path + ".keep")
                    val resetKept = if (keep.exists()) {
                        if (!keep.isFile || keep.length() != 1L || keep.readBytes().singleOrNull() != 1.toByte()) {
                            pdu.fill(0); return@synchronized null
                        }
                        true
                    } else false
                    val subId = readSubId(target)
                    if (subId == INVALID_SUB_ID) { pdu.fill(0); return@synchronized null }
                    Entry(token, pdu, baseDuringReset || File(target.path + ".reset").exists(), resetKept, downloadToken, downloadCreatedAt, subId)
                } catch (failure: Exception) {
                    pdu.fill(0)
                    throw failure
                }
            }
        } catch (_: Exception) { null }
    }

    /** A corrupt named entry blocks enumeration rather than disappearing from recovery. */
    fun all(): List<Entry>? = synchronized(lock) {
        val tokens = tokenNames() ?: return@synchronized null
        val result = mutableListOf<Entry>()
        for (token in tokens) {
            val item = read(token)
            if (item == null) {
                result.forEach { it.pdu.fill(0) }
                return@synchronized null
            }
            result += item
        }
        result
    }

    /** Validates one entry at a time so reset planning does not hold all PDU bytes. */
    fun planTokens(): List<String>? = synchronized(lock) {
        val tokens = tokenNames() ?: return@synchronized null
        for (token in tokens) {
            val item = read(token) ?: return@synchronized null
            item.pdu.fill(0)
        }
        tokens.map { "w$it" }
    }

    /** Link only to a durable transaction; never replace an existing link. */
    fun link(token: String, downloadToken: String, createdAt: Long): Boolean = synchronized(lock) {
        if (!downloadToken.matches(Regex("[a-f0-9]{32}")) || createdAt < 0) return@synchronized false
        val target = file(token) ?: return@synchronized false
        val entry = read(token) ?: return@synchronized false
        entry.pdu.fill(0)
        if (entry.downloadToken != null) return@synchronized entry.downloadToken == downloadToken &&
            (entry.downloadCreatedAt == null || entry.downloadCreatedAt == createdAt)
        val link = File(target.path + ".link")
        try {
            if (!link.createNewFile()) return@synchronized false
            java.io.FileOutputStream(link).use { output ->
                output.write("$downloadToken:$createdAt".toByteArray(Charsets.US_ASCII))
                output.fd.sync()
            }
            val checked = read(token) ?: return@synchronized false
            checked.pdu.fill(0)
            checked.downloadToken == downloadToken && checked.downloadCreatedAt == createdAt
        } catch (_: Exception) { false }
    }

    /** Called only after reset has classified this linked notification as normal. */
    fun markKeptAfterReset(token: String): Boolean = synchronized(lock) {
        val target = file(token) ?: return@synchronized false
        val entry = read(token) ?: return@synchronized false
        entry.pdu.fill(0)
        if (entry.resetKept) return@synchronized true
        val marker = File(target.path + ".keep")
        val atomic = AtomicFile(marker)
        if (File(marker.path + ".new").exists()) return@synchronized false
        var output: java.io.FileOutputStream? = null
        try {
            output = atomic.startWrite()
            output.write(1)
            atomic.finishWrite(output)
            output = null
            val checked = read(token) ?: return@synchronized false
            checked.pdu.fill(0)
            checked.resetKept
        } catch (_: Exception) {
            output?.let { atomic.failWrite(it) }
            false
        }
    }

    /** Caller must hold a confirmed-reset deletion authority and suppression fingerprint. */
    fun deleteForConfirmedReset(token: String): Boolean = deleteOwnedFiles(token)

    /** Caller must have durably verified the linked download or a reset suppression. */
    fun deleteAfterLinkedCompletion(token: String): Boolean = deleteOwnedFiles(token)

    private fun deleteOwnedFiles(token: String): Boolean = synchronized(lock) {
        val target = file(token) ?: return@synchronized false
        if (listOf(".new", ".keep.new", ".keep.bak", ".sub.new", ".sub.bak").any { File(target.path + it).exists() }) return@synchronized false
        for (suffix in listOf(".reset", ".link", ".keep", ".sub")) {
            val marker = File(target.path + suffix)
            if (marker.exists() && !marker.delete() && marker.exists()) return@synchronized false
        }
        AtomicFile(target).delete()
        val remaining = if (directory.exists()) directory.list()?.toSet() ?: return@synchronized false else emptySet()
        listOf(target.name, target.name + ".bak", target.name + ".new", target.name + ".reset", target.name + ".link", target.name + ".keep", target.name + ".sub", target.name + ".sub.new", target.name + ".sub.bak")
            .none { it in remaining }
    }

    private fun file(token: String): File? {
        if (!token.matches(Regex("[a-f0-9]{64}"))) return null
        val target = File(directory, "$token.wap")
        return target.takeIf { MmsTransactions.isContained(directory, it) }
    }

    private fun tokenNames(): List<String>? {
        if (!directory.exists()) return emptyList()
        val files = directory.listFiles() ?: return null
        if (files.any { !it.name.matches(Regex("[a-f0-9]{64}\\.wap(?:\\.(?:bak|reset|link|keep|sub))?")) }) return null
        return files.mapNotNull { entry ->
            Regex("^([a-f0-9]{64})\\.wap(?:\\.(?:bak|reset|link|keep|sub))?$").matchEntire(entry.name)?.groupValues?.get(1)
        }.distinct().sorted()
    }

    private fun checksum(pdu: ByteArray, duringReset: Boolean): ByteArray = MessageDigest.getInstance("SHA-256").run {
        update(if (duringReset) 1.toByte() else 0.toByte())
        digest(pdu)
    }

    private companion object { const val VERSION = 1; const val INVALID_SUB_ID = -2; val lock = Any() }
}
