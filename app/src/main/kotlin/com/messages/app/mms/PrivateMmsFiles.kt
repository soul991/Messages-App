package com.messages.app.mms

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/** App-private, non-cache staging. Never publishes a PDU through a FileProvider. */
internal class PrivateMmsFiles(private val directory: File, private val downloadDirectory: File, private val maxBytes: Long) {
    private val lock = Companion.lock

    fun resolve(token: String): File? {
        if (!token.matches(Regex("[a-f0-9]{32}"))) return null
        val file = File(directory, "$token.pdu")
        val root = runCatching { directory.canonicalFile.path + File.separator }.getOrNull() ?: return null
        return file.takeIf { runCatching { it.canonicalFile.path.startsWith(root) }.getOrDefault(false) }
    }

    /** A durable second copy is made; the download remains untouched until verified save. */
    fun stage(token: String, source: File): File? = synchronized(lock) {
        val destination = resolve(token) ?: return@synchronized null
        if (!isDownload(source) || !source.isFile || source.length() <= 0 || source.length() > maxBytes) return@synchronized null
        if (!directory.isDirectory && !directory.mkdirs()) return@synchronized null
        if (destination.exists()) return@synchronized destination.takeIf { sameBytes(source, it) }
        var temporary: File? = null
        try {
            temporary = File(directory, "$token.tmp")
            FileInputStream(source).use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(8192)
                    var copied = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        check(copied <= maxBytes)
                        output.write(buffer, 0, count)
                    }
                    check(copied > 0)
                    output.fd.sync()
                }
            }
            check(sameBytes(source, temporary))
            check(temporary.renameTo(destination))
            destination
        } catch (_: Exception) {
            temporary?.delete()
            null
        }
    }

    /** Both copies are retained unless the caller has positively verified the saved message. */
    fun deleteAfterVerified(token: String, source: File?, verified: Boolean): Boolean = synchronized(lock) {
        if (!verified) return@synchronized false
        val privateCopy = resolve(token) ?: return@synchronized false
        if (!privateCopy.isFile) return@synchronized source == null || !source.exists()
        if (source != null && source.exists() && (!isDownload(source) || !sameBytes(source, privateCopy))) {
            return@synchronized false
        }
        if (!privateCopy.delete() && privateCopy.exists()) return@synchronized false
        source == null || !source.exists() || source.delete()
    }

    /** Only call for a token marked for deletion in a durably sealed, confirmed reset plan. */
    fun deleteAfterConfirmedReset(token: String, source: File?): Boolean = synchronized(lock) {
        val privateCopy = resolve(token) ?: return@synchronized false
        if (source != null && !isDownload(source)) return@synchronized false
        val partial = File(directory, "$token.tmp")
        if (partial.exists() && !partial.delete() && partial.exists()) return@synchronized false
        if (privateCopy.exists() && !privateCopy.delete() && privateCopy.exists()) return@synchronized false
        if (source != null && source.exists() && !source.delete() && source.exists()) return@synchronized false
        true
    }

    /** A durable verification record permits idempotent cleanup after either copy was removed. */
    fun deleteAfterRecordedVerification(token: String, source: File?, expectedSha256: String): Boolean =
        deleteMatchingCopies(token, source, expectedSha256)

    /** For a redelivery matching a previously confirmed reset deletion. */
    fun deleteSuppressedRedelivery(token: String, source: File?, expectedSha256: String): Boolean =
        deleteMatchingCopies(token, source, expectedSha256)

    private fun deleteMatchingCopies(token: String, source: File?, expectedSha256: String): Boolean = synchronized(lock) {
        if (!expectedSha256.matches(Regex("[a-f0-9]{64}"))) return@synchronized false
        val privateCopy = resolve(token) ?: return@synchronized false
        if (source != null && !isDownload(source)) return@synchronized false
        for (file in listOfNotNull(privateCopy, source)) {
            if (file.exists() && sha256(file) != expectedSha256) return@synchronized false
        }
        if (privateCopy.exists() && !privateCopy.delete() && privateCopy.exists()) return@synchronized false
        if (source != null && source.exists() && !source.delete() && source.exists()) return@synchronized false
        true
    }

    private fun sha256(file: File): String? = try {
        if (!file.isFile || file.length() <= 0 || file.length() > maxBytes) null else {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(8192)
                var count = 0L
                try {
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        count += read
                        check(count <= maxBytes)
                        digest.update(buffer, 0, read)
                    }
                    check(count > 0)
                } finally { buffer.fill(0) }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (_: Exception) { null }

    private fun isDownload(file: File): Boolean = runCatching {
        val root = downloadDirectory.canonicalFile.path + File.separator
        file.canonicalFile.path.startsWith(root)
    }.getOrDefault(false)

    private fun sameBytes(first: File, second: File): Boolean = try {
        if (first.length() != second.length() || second.length() > maxBytes) false else {
            FileInputStream(first).use { a -> FileInputStream(second).use { b ->
                val left = ByteArray(8192)
                val right = ByteArray(8192)
                var equal = true
                while (true) {
                    val n = a.read(left)
                    val m = b.read(right)
                    if (n != m) { equal = false; break }
                    if (n < 0) break
                    for (i in 0 until n) if (left[i] != right[i]) { equal = false; break }
                    if (!equal) break
                }
                equal
            } }
        }
    } catch (_: Exception) { false }

    private companion object { val lock = Any() }
}
