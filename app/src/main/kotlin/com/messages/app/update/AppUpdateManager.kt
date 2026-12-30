package com.messages.app.update

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.messages.app.MessagesApp
import com.messages.app.R
import com.messages.app.net.SafeHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response
import okhttp3.Request
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * In-app APK download engine with Chrome-style notification progress.
 *
 * Downloads the APK from the GitHub release asset URL using a dedicated
 * OkHttpClient with a GitHub-host allowlist, hop-by-hop HTTPS redirect checks,
 * public-DNS validation and a hard byte ceiling. Writes to `cacheDir/updates/`
 * which is registered in `file_paths.xml` for [FileProvider] access.
 *
 * Emits [DownloadState] through a coroutine [Flow] for the UI's progress
 * bar, and simultaneously updates a notification in the notification bar
 * (like Chrome's download notifications).
 */
object AppUpdateManager {

    /** States emitted during download. */
    sealed class DownloadState {
        object Idle : DownloadState()
        data class Downloading(val progress: Int, val bytesDownloaded: Long, val totalBytes: Long) : DownloadState()
        object Complete : DownloadState()
        data class Failed(val error: String) : DownloadState()
    }

    private const val NOTIFICATION_ID = -301
    private const val REQUEST_CODE_INSTALL = 9_311
    const val OPEN_UPDATES = "com.messages.app.action.OPEN_UPDATES"
    private val transfer = Mutex()
    private const val MAX_REDIRECTS = 4
    internal const val MAX_APK_BYTES = 150L * 1024 * 1024
    private val releaseAssetHosts = setOf(
        "github.com",
        "release-assets.githubusercontent.com",
        "objects.githubusercontent.com",
    )

    /** Large-download client with public DNS checks; redirects are validated hop by hop. */
    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(SafeHttp.PublicOnlyDns)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.MINUTES)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    internal fun validatedAssetUrl(raw: String): HttpUrl {
        val url = raw.toHttpUrlOrNull()
            ?: throw IOException("Invalid release asset URL")
        if (!url.isHttps || url.port != 443 ||
            url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.host !in releaseAssetHosts
        ) {
            throw IOException("Untrusted release asset URL")
        }
        return url
    }

    /** Follow only HTTPS GitHub release redirects, revalidating every hop. */
    private fun executeReleaseDownload(raw: String): Response {
        var current = validatedAssetUrl(raw)
        for (redirectCount in 0..MAX_REDIRECTS) {
            val response = downloadClient.newCall(
                Request.Builder()
                    .url(current)
                    .header("Accept", "application/octet-stream")
                    .build(),
            ).execute()
            if (!response.isRedirect) return response

            val location = response.header("Location")
            val next = location?.let(current::resolve)
            response.close()
            if (redirectCount == MAX_REDIRECTS || next == null) {
                throw IOException("Release download redirect limit exceeded")
            }
            current = validatedAssetUrl(next.toString())
        }
        throw IOException("Release download redirect limit exceeded")
    }

    private fun updatesDir(context: Context): File =
        File(context.cacheDir, "updates").also { it.mkdirs() }

    internal fun openUpdates(context: Context): PendingIntent = PendingIntent.getActivity(
        context, REQUEST_CODE_INSTALL,
        Intent(context, com.messages.app.MainActivity::class.java).apply {
            action = OPEN_UPDATES
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notify(context: Context, version: String, percent: Int?) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching {
            val builder = NotificationCompat.Builder(context, MessagesApp.CH_DOWNLOAD)
                .setSmallIcon(R.drawable.ic_stat_message)
                .setOnlyAlertOnce(true)
                .setOngoing(percent != null)
                .setAutoCancel(percent == null)
            if (percent == null) {
                builder.setContentTitle(context.getString(R.string.download_notif_complete, version))
                    .setContentText(context.getString(R.string.download_notif_tap_install))
                    .setContentIntent(openUpdates(context))
            } else {
                builder.setContentTitle(context.getString(R.string.download_notif_title, version))
                    .setProgress(100, percent, false)
            }
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }
    }

    private fun target(context: Context, info: UpdateCheck.ReleaseInfo): File {
        require(info.sha256.matches(Regex("[a-f0-9]{64}")))
        require(UpdateCheck.isNewer(info.version, com.messages.app.BuildConfig.VERSION_NAME))
        return File(updatesDir(context), "Messages-${info.version}-${info.sha256}.apk")
    }

    /** Recheck cached bytes on notification taps, rotation and return from system settings. */
    internal fun cached(context: Context): UpdateCheck.ReleaseInfo? {
        val pattern = Regex("""Messages-([0-9.]{1,48})-([a-f0-9]{64})\.apk""")
        for (file in listCachedApks(context).sortedByDescending { it.lastModified() }) {
            val match = pattern.matchEntire(file.name) ?: continue
            val version = match.groupValues[1]
            if (!UpdateCheck.isNewer(version, com.messages.app.BuildConfig.VERSION_NAME)) continue
            val info = UpdateCheck.ReleaseInfo(version, "v$version", "", "", "", file.length(), "", match.groupValues[2])
            if (verifiedFile(context, info) != null) return info
        }
        return null
    }

    internal fun verifiedFile(context: Context, info: UpdateCheck.ReleaseInfo): File? = runCatching {
        target(context, info).takeIf { UpdateArtifact.verified(context, it, info) }
    }.getOrNull()

    fun download(context: Context, info: UpdateCheck.ReleaseInfo): Flow<DownloadState> = flow {
        if (!transfer.tryLock()) {
            emit(DownloadState.Failed("busy"))
            return@flow
        }
        var partial: File? = null
        var completed = false
        try {
            val file = target(context, info)
            val total = info.apkSizeBytes
            check(total in 1L..MAX_APK_BYTES)
            check(info.apkUrl == "${UpdateCheck.REPO_URL}/releases/download/${info.tagName}/Messages.apk")
            val dir = updatesDir(context)
            val staging = File(dir, "staging").apply { mkdirs() }
            staging.listFiles()?.forEach { it.delete() }
            val temp = File.createTempFile("incoming-", ".apk", staging)
            partial = temp
            emit(DownloadState.Downloading(0, 0L, total))
            notify(context, info.version, 0)
            executeReleaseDownload(info.apkUrl).use { response ->
                check(response.code == 200)
                val body = checkNotNull(response.body)
                check(body.contentLength() == -1L || body.contentLength() == total)
                UpdateArtifact.copyExact(body.byteStream(), temp, total) { bytes ->
                    val percent = (bytes * 100 / total).toInt()
                    emit(DownloadState.Downloading(percent, bytes, total))
                    if (percent % 5 == 0) notify(context, info.version, percent)
                }
            }
            currentCoroutineContext().ensureActive()
            if (!UpdateArtifact.verified(context, temp, info)) {
                emit(DownloadState.Failed("verification"))
                return@flow
            }
            currentCoroutineContext().ensureActive()
            check(temp.renameTo(file))
            listCachedApks(context).filter { it != file }.forEach { it.delete() }
            completed = true
            notify(context, info.version, null)
            emit(DownloadState.Complete)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emit(DownloadState.Failed("download"))
        } finally {
            partial?.delete()
            if (!completed) cancelNotification(context)
            transfer.unlock()
        }
    }.flowOn(Dispatchers.IO)

    fun cancelNotification(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    /** Only an explicit action in the update screen can request installation. */
    internal fun permissionIntent(context: Context) =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    suspend fun installApk(context: Context, info: UpdateCheck.ReleaseInfo): Boolean {
        val file = kotlinx.coroutines.withContext(Dispatchers.IO) { verifiedFile(context, info) } ?: return false
        return runCatching {
            check(context.packageManager.canRequestPackageInstalls())
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.isSuccess
    }

    // ---- Cache management --------------------------------------------------

    /** List all downloaded APK files in the updates cache. */
    fun listCachedApks(context: Context): List<File> =
        updatesDir(context).listFiles { f -> f.extension.equals("apk", ignoreCase = true) }
            ?.toList().orEmpty()

    /** Total size of cached APKs in bytes. */
    fun cachedSizeBytes(context: Context): Long =
        listCachedApks(context).sumOf { it.length() }

    /** Delete all cached APK downloads. */
    fun clearCache(context: Context): Int {
        val files = listCachedApks(context)
        val removed = files.count { it.delete() }
        if (removed > 0) cancelNotification(context)
        return removed
    }

    /** Format bytes to a human-readable string. */
    fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024 * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
    }
}
