package com.messages.app.drive

import android.accounts.Account
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Minimal Google Drive REST client for the app-private `appDataFolder`
 * (§8.3). Uses the drive.appdata scope ONLY — the app cannot see the user's
 * real Drive files, and other apps cannot see our backups. Plain REST over
 * HttpURLConnection; the OAuth token comes from GMS for the signed-in
 * account (no client secret in the app — the Cloud Console Android OAuth
 * client is matched by package name + signing SHA-1, see
 * README.md).
 *
 * All methods are blocking — call from Dispatchers.IO.
 */
class DriveClient(private val context: Context, private val account: Account) {

    data class RemoteFile(
        val id: String,
        val name: String,
        val size: Long,
        val createdTime: String,
    )

    // Retain only the OAuth classification, never a response body in a Throwable.
    class DriveHttpException(val code: Int, detail: String) : Exception("HTTP $code") {
        val accessDenied = code == 403 || detail.contains("access_denied", ignoreCase = true)
    }

    /** Thrown when GMS needs the user to re-consent; [intent] must be launched to recover. */
    class RecoverableAuthException(val intent: Intent) :
        Exception("Google needs additional permission to continue")

    private fun token(): String =
        try {
            GoogleAuthUtil.getToken(context, account, "oauth2:$SCOPE")
        } catch (e: UserRecoverableAuthException) {
            val recoveryIntent = e.intent
            if (recoveryIntent != null) {
                Log.w(TAG, "token fetch needs user recovery")
                throw RecoverableAuthException(recoveryIntent)
            }
            Log.w(TAG, "token fetch needs user recovery but GMS gave no recovery intent")
            throw e
        } catch (e: GoogleAuthException) {
            Log.w(TAG, "token fetch failed (auth)")
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "token fetch failed (network)")
            throw e
        }

    /**
     * List files in the app data folder, newest first.
     *
     * R-07: this used to request a single page of 25 without asking for
     * `nextPageToken`. Once a user accumulated more than 25 objects the master
     * key file could fall off the end of the list, the caller would conclude no
     * key existed, and a SECOND key would be minted — splitting snapshots across
     * two keys and breaking later restores. Every page is now walked, and
     * [query] lets callers ask for an exact filename instead of scanning.
     */
    fun list(query: String? = null): List<RemoteFile> = try {
        listPages(query) { url -> request("GET", url) }
    } catch (e: IncompleteListing) {
        throw IOException(context.getString(com.messages.app.R.string.drive_incomplete_listing), e)
    }

    internal class IncompleteListing : IOException()

    // Callers make key creation and retention decisions based on absence. Never
    // return a prefix as a successful listing, even when a page is empty.
    internal fun listPages(query: String?, fetch: (String) -> String): List<RemoteFile> {
        val out = mutableListOf<RemoteFile>()
        val seen = mutableSetOf<String>()
        var pageToken: String? = null
        do {
            val params = buildList {
                add("spaces=appDataFolder")
                add("pageSize=$PAGE_SIZE")
                add("orderBy=createdTime desc")
                add("fields=nextPageToken,incompleteSearch,files(id,name,size,createdTime)")
                query?.let { add("q=" + URLEncoder.encode(it, "UTF-8")) }
                pageToken?.let { add("pageToken=" + URLEncoder.encode(it, "UTF-8")) }
            }.joinToString("&")
            val json = JSONObject(fetch("https://www.googleapis.com/drive/v3/files?$params"))
            if (json.optBoolean("incompleteSearch")) throw IncompleteListing()
            val files = json.getJSONArray("files")
            if (files.length() > MAX_LISTED_FILES - out.size) throw IncompleteListing()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                out += RemoteFile(
                    id = f.getString("id"),
                    name = f.getString("name"),
                    size = f.optString("size", "0").toLongOrNull() ?: 0L,
                    createdTime = f.optString("createdTime"),
                )
            }
            pageToken = if (json.isNull("nextPageToken")) null else json.getString("nextPageToken")
            if (pageToken != null && (pageToken.isBlank() || !seen.add(pageToken) ||
                    seen.size >= MAX_LIST_PAGES || out.size >= MAX_LISTED_FILES)
            ) throw IncompleteListing()
        } while (pageToken != null)
        return out
    }

    /** Exact-name lookup, correctly paginated and escaped (R-07). */
    fun findByName(name: String): List<RemoteFile> {
        val escaped = name.replace("\\", "\\\\").replace("'", "\\'")
        return list("name = '$escaped' and trashed = false")
    }

    /** Multipart upload into the app data folder; returns the new file id. */
    fun upload(
        name: String,
        bytes: ByteArray,
        onProgress: ((sent: Long, total: Long) -> Unit)? = null,
    ): String {
        val boundary = "messages-backup-${System.nanoTime()}"
        val metadata = JSONObject()
            .put("name", name)
            .put("parents", org.json.JSONArray().put("appDataFolder"))
            .toString()
        val body = ByteArrayOutputStream().apply {
            write("--$boundary\r\n".toByteArray())
            write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray())
            write(metadata.toByteArray())
            write("\r\n--$boundary\r\n".toByteArray())
            write("Content-Type: application/octet-stream\r\n\r\n".toByteArray())
            write(bytes)
            write("\r\n--$boundary--\r\n".toByteArray())
        }.toByteArray()
        val response = request(
            "POST",
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,sha256Checksum",
            body,
            "multipart/related; boundary=$boundary",
            onProgress,
        )
        val metadataResponse = JSONObject(response)
        val id = metadataResponse.getString("id")
        require(id.isNotBlank())
        if (name.endsWith(".mbk")) {
            val checksum = metadataResponse.optString("sha256Checksum")
            check(snapshotMatches(bytes, checksum) { download(id, bytes.size.toLong()) }) {
                "Backup upload could not be verified"
            }
        }
        return id
    }

    // Drive can omit checksums. In that case verify the exact bounded ciphertext before retention runs.
    internal fun snapshotMatches(bytes: ByteArray, checksum: String, readBack: () -> ByteArray): Boolean {
        if (checksum.isBlank()) return bytes.contentEquals(readBack())
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }.equals(checksum, ignoreCase = true)
    }

    /**
     * Whole-file download, hard-capped (R-10). [maxBytes] defaults to the
     * largest envelope the crypto layer will accept, so a hostile or
     * misconfigured server cannot stream unbounded data into app heap.
     */
    fun download(
        fileId: String,
        maxBytes: Long = MAX_DOWNLOAD_BYTES,
        onProgress: ((got: Long, total: Long) -> Unit)? = null,
    ): ByteArray = requestBytes(
        "GET", "https://www.googleapis.com/drive/v3/files/$fileId?alt=media",
        onReadProgress = onProgress,
        maxBytes = maxBytes,
    )

    /**
     * First [maxBytes] of a file — enough to read a backup header without
     * pulling a whole snapshot down for the chooser.
     *
     * R-10: a server or proxy that ignores `Range` answers 200 with the ENTIRE
     * object, which silently turned a few-KB header probe into a full download.
     * The read is now capped at [maxBytes] regardless of status, so a non-206
     * response costs at most one buffer.
     */
    fun downloadPrefix(fileId: String, maxBytes: Int): ByteArray = requestBytes(
        "GET", "https://www.googleapis.com/drive/v3/files/$fileId?alt=media",
        rangeHeader = "bytes=0-${maxBytes - 1}",
        maxBytes = maxBytes.toLong(),
    )

    fun delete(fileId: String) {
        request("DELETE", "https://www.googleapis.com/drive/v3/files/$fileId")
    }

    private fun request(
        method: String,
        url: String,
        body: ByteArray? = null,
        contentType: String? = null,
        onProgress: ((sent: Long, total: Long) -> Unit)? = null,
    ): String = String(requestBytes(method, url, body, contentType, onProgress), Charsets.UTF_8)

    private fun requestBytes(
        method: String,
        url: String,
        body: ByteArray? = null,
        contentType: String? = null,
        onProgress: ((sent: Long, total: Long) -> Unit)? = null,
        rangeHeader: String? = null,
        onReadProgress: ((got: Long, total: Long) -> Unit)? = null,
        maxBytes: Long = 4L * 1024 * 1024,
    ): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        val usedToken = token()
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            conn.setRequestProperty("Authorization", "Bearer $usedToken")
            if (rangeHeader != null) conn.setRequestProperty("Range", rangeHeader)
            conn.connectTimeout = 30_000
            conn.readTimeout = 120_000
            if (body != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(body.size)
                if (contentType != null) conn.setRequestProperty("Content-Type", contentType)
                conn.outputStream.use { out ->
                    var sent = 0
                    while (sent < body.size) {
                        val chunkSize = minOf(UPLOAD_CHUNK_BYTES, body.size - sent)
                        out.write(body, sent, chunkSize)
                        sent += chunkSize
                        onProgress?.invoke(sent.toLong(), body.size.toLong())
                    }
                }
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                // Some error pages contain account data. Inspect only a bounded prefix.
                val err = runCatching {
                    conn.errorStream?.bufferedReader()?.use { reader ->
                        val chars = CharArray(4096)
                        var used = 0
                        while (used < chars.size) {
                            val n = reader.read(chars, used, chars.size - used)
                            if (n <= 0) break
                            used += n
                        }
                        String(chars, 0, used)
                    }
                }.getOrNull().orEmpty()
                Log.w(TAG, "Drive HTTP $method failed ($code)")
                // An expired token must not poison the GMS cache — clear the
                // exact token we just used, not a freshly re-fetched one.
                if (code == 401) {
                    runCatching { GoogleAuthUtil.clearToken(context, usedToken) }
                }
                throw DriveHttpException(code, err)
            }
            // Chunked read so restore can show live download progress.
            // contentLengthLong is -1 when the server doesn't say — callers
            // get total<=0 and should treat the progress as indeterminate.
            val total = conn.contentLengthLong
            // R-10: refuse before reading when the server announces more than
            // the caller is willing to hold.
            if (rangeHeader == null && total > maxBytes) {
                throw DriveHttpException(code, "Response of $total bytes exceeds the $maxBytes cap")
            }
            val outBuf = ByteArrayOutputStream()
            conn.inputStream.use { ins ->
                val buf = ByteArray(UPLOAD_CHUNK_BYTES)
                var got = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    // Stop at the cap even when Content-Length lied or a proxy
                    // ignored our Range header and returned 200 + whole object.
                    if (rangeHeader == null && n > maxBytes - got) {
                        throw DriveHttpException(code, "Response exceeds limit")
                    }
                    val allowed = minOf(n.toLong(), maxBytes - got).toInt()
                    outBuf.write(buf, 0, allowed)
                    got += allowed
                    onReadProgress?.invoke(got, total)
                    if (got >= maxBytes && rangeHeader != null) break
                }
            }
            return outBuf.toByteArray()
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        private const val TAG = "DriveBackup"
        private const val UPLOAD_CHUNK_BYTES = 64 * 1024

        /** R-07: full page size, so key lookups need few round trips. */
        private const val PAGE_SIZE = 1000

        /** R-07: stop walking pages long before an unbounded server can OOM us. */
        private const val MAX_LISTED_FILES = 10_000
        private const val MAX_LIST_PAGES = 100

        /**
         * R-10: default read cap, matching the largest envelope BackupCrypto
         * will accept. Nothing legitimate in the appDataFolder is bigger.
         */
        const val MAX_DOWNLOAD_BYTES = 512L * 1024 * 1024
    }
}
