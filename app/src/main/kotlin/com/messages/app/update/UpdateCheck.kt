package com.messages.app.update

import android.content.Context
import com.messages.app.BuildConfig
import com.messages.app.net.SafeHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** User-initiated checks use only the public GitHub API, without credentials. */
object UpdateCheck {
    const val REPOSITORY = "soul991/Messages-App"
    const val REPO_URL = "https://github.com/$REPOSITORY"
    const val COMMITS_URL = "$REPO_URL/commits/main"
    const val NOTICES_URL = "$REPO_URL/blob/main/THIRD_PARTY_NOTICES.md"
    const val RELEASES_LATEST_URL = "https://api.github.com/repos/$REPOSITORY/releases/latest"
    private const val RELEASES = "$REPO_URL/releases"

    // Repository browsing is separate from update checks. No GitHub credentials ship in the APK.
    const val SOURCE_LINKS_ENABLED = true

    /** GitHub's JSON is small; anything larger is a wrong or hostile response. */
    private const val MAX_BYTES = 256 * 1024

    private const val PREFS = "update_check"
    private const val K_AUTO = "auto_check"
    private const val K_NOTIFY = "notify_updates"
    private const val K_LAST_SEEN = "last_notified_tag"

    /**
     * Metadata parsed from a GitHub release JSON response.
     * Carried by [UpdateResult.Available] for the UI and download engine.
     */
    data class ReleaseInfo(
        val version: String,
        val tagName: String,
        val publishedAt: String,
        val changelog: String,
        val apkUrl: String,
        val apkSizeBytes: Long,
        val htmlUrl: String,
        val sha256: String,
    )

    /** The outcome of one check. Every failure mode is a value, never a throw. */
    sealed class UpdateResult {
        /** Installed version is current (or ahead of) the latest release. */
        data class UpToDate(val current: String) : UpdateResult()

        data class Available(val releaseInfo: ReleaseInfo) : UpdateResult()

        /** No public release is visible. Never report this as up to date. */
        object Unavailable : UpdateResult()

        /** No network, DNS failure, timeout, or the host was unreachable. */
        object Offline : UpdateResult()

        /** A 200 that was not the JSON we expect, or had no usable tag. */
        object Malformed : UpdateResult()
    }

    // ---- Settings ----------------------------------------------------------

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Weekly background check. Off until the user enables it in Settings. */
    fun autoCheckEnabled(context: Context): Boolean =
        prefs(context).getBoolean(K_AUTO, false)

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(K_AUTO, enabled).apply()
        UpdateCheckWorker.reschedule(context)
    }

    /** Whether a background check may post a notification. Default ON. */
    fun notifyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(K_NOTIFY, true)

    fun setNotifyEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(K_NOTIFY, enabled).apply()
    }

    /**
     * Last tag the user was notified about, so a weekly worker announces any
     * given release exactly once instead of every week until they upgrade.
     */
    internal fun lastNotifiedTag(context: Context): String? =
        prefs(context).getString(K_LAST_SEEN, null)

    internal fun setLastNotifiedTag(context: Context, tag: String) {
        prefs(context).edit().putString(K_LAST_SEEN, tag).apply()
    }

    // ---- The check ---------------------------------------------------------

    /**
     * Perform one check. Blocking I/O — callers must be off the main thread
     * (the settings screen uses `Dispatchers.IO`, the worker is a
     * `CoroutineWorker`).
     */
    fun check(current: String = BuildConfig.VERSION_NAME): UpdateResult {
        val request = okhttp3.Request.Builder()
            .url(RELEASES_LATEST_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Messages-Android")
            .build()
        return try {
            // SafeHttp does not follow redirects or send cookies. Do not forward the
            // request to another repository or treat an inaccessible feed as current.
            SafeHttp.client.newCall(request).execute().use { response ->
                responseError(response.code)?.let { return it }
                val body = response.body ?: return UpdateResult.Malformed
                if (body.contentType()?.subtype?.endsWith("json", ignoreCase = true) != true ||
                    body.contentLength() > MAX_BYTES
                ) return UpdateResult.Malformed
                val source = body.source()
                if (source.request(MAX_BYTES + 1L)) return UpdateResult.Malformed
                parseRelease(source.readUtf8(), current)
            }
        } catch (_: java.io.IOException) {
            UpdateResult.Offline
        }
    }

    internal fun responseError(code: Int): UpdateResult? = when (code) {
        200 -> null
        401, 403, 404, 429 -> UpdateResult.Unavailable
        else -> UpdateResult.Offline
    }

    private val versionTag = Regex("""[vV]?[0-9]+(?:\.[0-9]+)*""")

    /** Accept only a stable tag and its own Messages.apk. Never download an HTML page. */
    internal fun parseRelease(body: String, current: String): UpdateResult {
        val root = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: return UpdateResult.Malformed
        val tag = root.string("tag_name") ?: return UpdateResult.Malformed
        if (segments(tag) == null || segments(current) == null) return UpdateResult.Malformed
        for (key in listOf("draft", "prerelease")) {
            val flag = root[key] ?: return UpdateResult.Malformed
            if (flag !is JsonPrimitive || flag.isString || flag.booleanOrNull != false) {
                return UpdateResult.Malformed
            }
        }
        val version = tag.removePrefix("v").removePrefix("V")
        if (!isNewer(version, current)) return UpdateResult.UpToDate(current)

        val url = "$RELEASES/download/$tag/Messages.apk"
        val asset = (root["assets"] as? JsonArray)?.filterIsInstance<JsonObject>()
            ?.singleOrNull { it.string("name") == "Messages.apk" }
            ?: return UpdateResult.Malformed
        if (asset.string("browser_download_url") != url) return UpdateResult.Malformed
        val size = (asset["size"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
            ?: return UpdateResult.Malformed
        if (size !in 1L..AppUpdateManager.MAX_APK_BYTES) return UpdateResult.Malformed

        val digest = asset.string("digest") ?: return UpdateResult.Malformed
        if (!Regex("sha256:[a-fA-F0-9]{64}").matches(digest)) return UpdateResult.Malformed

        return UpdateResult.Available(
            ReleaseInfo(
                version = version,
                tagName = tag,
                publishedAt = root.string("published_at").orEmpty(),
                changelog = root.string("body").orEmpty().trim(),
                apkUrl = url,
                apkSizeBytes = size,
                htmlUrl = "$RELEASES/tag/$tag",
                sha256 = digest.substringAfter(':').lowercase(),
            ),
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /**
     * True when [candidate] is a strictly higher version than [current].
     *
     * Dotted numeric compare, shorter side zero-padded so `1.1` beats `1.0.9`
     * and 1.0 equals 1.0.0. Only stable numeric versions are comparable.
     */
    internal fun isNewer(candidate: String, current: String): Boolean {
        val a = segments(candidate) ?: return false
        val b = segments(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun segments(version: String): List<Int>? {
        if (version.length > 48 || !versionTag.matches(version)) return null
        return version.removePrefix("v").removePrefix("V").split('.').map {
            it.toIntOrNull() ?: return null
        }
    }
}
