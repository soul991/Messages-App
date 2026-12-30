package com.messages.app.update

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateManagerTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun backgroundChecksRequireOptInAndRespectSavedSettings() {
        assertFalse(UpdateCheck.autoCheckEnabled(context))
        val prefs = context.getSharedPreferences("update_check", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("auto_check", true).putBoolean("notify_updates", false).commit()
        assertTrue(UpdateCheck.autoCheckEnabled(context))
        assertFalse(UpdateCheck.notifyEnabled(context))
        UpdateCheck.setNotifyEnabled(context, true)
        assertTrue(UpdateCheck.notifyEnabled(context))
    }

    @Test fun permissionIsScopedToThisPackage() {
        val intent = AppUpdateManager.permissionIntent(context)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
        assertEquals(Uri.parse("package:${context.packageName}"), intent.data)
    }

    @Test fun acceptsOnlyMatchingNewerReleaseBuilds() {
        val installed = UpdateArtifact.Identity("com.messages.app", "1.0.0", 1, "signer", 26, 0)
        val next = installed.copy(version = "1.0.1", code = 2)
        fun ok(candidate: UpdateArtifact.Identity, version: String = "1.0.1") =
            UpdateArtifact.accepts(installed, candidate, version, 34)
        assertTrue(ok(next))
        for (bad in listOf(next.copy(signer = ""), next.copy(signer = "another"),
            next.copy(name = "com.messages.app.debug"), next.copy(version = "1.0.2"),
            next.copy(code = 1), next.copy(code = 0), next.copy(minSdk = 35),
            next.copy(flags = ApplicationInfo.FLAG_DEBUGGABLE), next.copy(flags = ApplicationInfo.FLAG_TEST_ONLY))) {
            assertFalse(ok(bad))
        }
        assertFalse(ok(next.copy(version = "0.9.0"), "0.9.0"))
        assertFalse(ok(next.copy(version = "1.0.0"), "1.0.0"))
    }

    @Test fun downloadEnforcesExactSizeAndReportsProgress() {
        val dest = File(context.cacheDir, "asset")
        val data = ByteArray(70_000) { it.toByte() }
        val progress = mutableListOf<Long>()
        fun copy(size: Long) = runBlocking {
            UpdateArtifact.copyExact(data.inputStream(), dest, size) { progress += it }
        }
        copy(data.size.toLong())
        assertArrayEquals(data, dest.readBytes())
        assertEquals(70000L, progress.last())
        assertTrue(progress.zipWithNext().all { (a,b) -> a < b })
        assertThrows(IllegalStateException::class.java) { copy(69999) }
        assertThrows(IllegalStateException::class.java) { copy(70001) }
        assertThrows(IllegalArgumentException::class.java) { copy(AppUpdateManager.MAX_APK_BYTES + 1) }
    }

    @Test fun corruptOrNonApkDataCannotEnterInstallerOrResumeAfterRestart() = runBlocking {
        val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val info = UpdateCheck.ReleaseInfo("1.0.1", "v1.0.1", "", "", "", 3, "", digest)
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "Messages-1.0.1-$digest.apk")
        file.writeText("abd")
        assertNull(AppUpdateManager.verifiedFile(context, info))
        file.writeText("abc")
        assertNull(AppUpdateManager.cached(context))
        assertFalse(AppUpdateManager.installApk(context, info))
        assertEquals(1, AppUpdateManager.clearCache(context))
        assertFalse(file.exists())
    }

    @Test fun redirectsMustUseGitHubAssetHostsAndStandardHttps() {
        for (url in listOf("http://github.com/a", "https://github.com:8443/a",
            "https://example.org/a", "https://user@github.com/a", "https://github.com.example.org/")) {
            assertThrows(java.io.IOException::class.java) { AppUpdateManager.validatedAssetUrl(url) }
        }
        val cdn = "release-assets.githubusercontent.com"
        assertEquals(cdn, AppUpdateManager.validatedAssetUrl("https://$cdn/path?key=value").host)
    }
}
