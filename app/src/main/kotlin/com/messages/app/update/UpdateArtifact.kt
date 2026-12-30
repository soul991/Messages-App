package com.messages.app.update

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** All checks are against the installed app and the metadata from the selected release. */
internal object UpdateArtifact {
    data class Identity(
        val name: String,
        val version: String?,
        val code: Long,
        val signer: String,
        val minSdk: Int,
        val flags: Int,
    )

    fun accepts(installed: Identity, candidate: Identity, advertised: String, sdk: Int): Boolean =
        candidate.name == installed.name && candidate.signer.isNotEmpty() &&
            candidate.signer == installed.signer && candidate.minSdk <= sdk &&
            candidate.flags and (ApplicationInfo.FLAG_DEBUGGABLE or ApplicationInfo.FLAG_TEST_ONLY) == 0 &&
            candidate.code > installed.code && candidate.version == advertised &&
            UpdateCheck.isNewer(advertised, installed.version ?: "")

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Suppress("DEPRECATION")
    private fun PackageInfo.identity(): Identity? {
        val signers = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
        val certificate = signers?.singleOrNull() ?: return null
        val app = applicationInfo ?: return null
        return Identity(
            packageName, versionName, PackageInfoCompat.getLongVersionCode(this),
            hex(MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray())),
            app.minSdkVersion, app.flags,
        )
    }

    @Suppress("DEPRECATION")
    fun verified(context: Context, file: File, info: UpdateCheck.ReleaseInfo): Boolean {
        if (!file.isFile || file.length() != info.apkSizeBytes ||
            file.length() !in 1L..AppUpdateManager.MAX_APK_BYTES
        ) return false
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                hash.update(buf, 0, n)
            }
        }
        if (hex(hash.digest()) != info.sha256) return false
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(context.packageName, flags).identity() ?: return false
        val apk = pm.getPackageArchiveInfo(file.absolutePath, flags)?.identity() ?: return false
        return accepts(installed, apk, info.version, Build.VERSION.SDK_INT)
    }

    suspend fun copyExact(input: InputStream, target: File, expected: Long, progress: suspend (Long) -> Unit) {
        require(expected in 1L..AppUpdateManager.MAX_APK_BYTES)
        target.outputStream().buffered().use { output ->
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            var lastPercent = -1L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                check(total <= expected)
                output.write(buffer, 0, n)
                val percent = total * 100 / expected
                if (percent != lastPercent) {
                    progress(total)
                    lastPercent = percent
                }
            }
            check(total == expected)
        }
    }
}
