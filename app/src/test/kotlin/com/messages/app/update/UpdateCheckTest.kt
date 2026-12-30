package com.messages.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateCheckTest {

    @Test
    fun `isNewer correctly compares semantic versions`() {
        assertTrue(UpdateCheck.isNewer("1.2.2", "1.2.1"))
        assertTrue(UpdateCheck.isNewer("2.0.0", "1.9.9"))
        assertTrue(UpdateCheck.isNewer("1.3", "1.2.9"))
        assertTrue(UpdateCheck.isNewer("v1.2.2", "1.2.1"))
        assertTrue(UpdateCheck.isNewer("1.2.10", "1.2.9"))

        assertFalse(UpdateCheck.isNewer("1.2.1", "1.2.1"))
        assertFalse(UpdateCheck.isNewer("1.2.0", "1.2.1"))
        assertFalse(UpdateCheck.isNewer("1.1.9", "1.2.0"))
        assertFalse(UpdateCheck.isNewer("v1.2.1", "1.2.1"))
    }

    private val repo = "https://github.com/soul991/Messages-App"
    private val download = "$repo/releases/download/v1.2.2/Messages.apk"
    private val hash = "ab".repeat(32)
    private val apk = """{"name":"Messages.apk","browser_download_url":"$download","size":36900000,"digest":"sha256:$hash"}"""

    private fun release(assets: String = apk, tag: String = "v1.2.2") = """
        {
            "tag_name": "$tag",
            "published_at": "2026-09-01T12:00:00Z",
            "body": "## What's New\n- In-app update engine",
            "html_url": "https://example.invalid/unrelated",
            "draft": false, "prerelease": false,
            "assets": [$assets]
        }
    """.trimIndent()

    @Test
    fun manualChecksDistinguishInaccessibleReleasesFromCurrentVersions() {
        assertTrue(UpdateCheck.SOURCE_LINKS_ENABLED)
        for (code in listOf(401, 403, 404, 429)) {
            assertEquals(UpdateCheck.UpdateResult.Unavailable, UpdateCheck.responseError(code))
        }
        assertEquals(UpdateCheck.UpdateResult.Offline, UpdateCheck.responseError(503))
        assertEquals(null, UpdateCheck.responseError(200))
        assertEquals(repo, UpdateCheck.REPO_URL)
        assertEquals("$repo/commits/main", UpdateCheck.COMMITS_URL)
        assertEquals("$repo/blob/main/THIRD_PARTY_NOTICES.md", UpdateCheck.NOTICES_URL)
        assertEquals("https://api.github.com/repos/soul991/Messages-App/releases/latest", UpdateCheck.RELEASES_LATEST_URL)
    }

    @Test
    fun onlyUserConfirmedInstallationIsDeclared() {
        val strings = File("src/main/res/values/strings.xml").readText()
        val site = "https://soul991.github.io/messages-site"
        val links = Regex("""https?://[^\s<"]+""").findAll(strings).map { it.value }.toSet()
        assertEquals(setOf("$site/privacy.html", "$site/terms.html"), links)
        assertFalse(strings.contains("github.com/soul991/Messages-App"))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        assertFalse(manifest.contains("android.permission.INSTALL_PACKAGES"))
    }

    @Test
    fun stableReleaseUsesTheMatchingAssetAndCanonicalPage() {
        val other = """{"name":"Messages-debug.apk","size":500,"browser_download_url":"https://example.invalid/debug.apk"}"""
        val result = UpdateCheck.parseRelease(release("$other,$apk"), "1.0.0")
        val info = (result as UpdateCheck.UpdateResult.Available).releaseInfo
        assertEquals("1.2.2", info.version)
        assertEquals("v1.2.2", info.tagName)
        assertEquals("2026-09-01T12:00:00Z", info.publishedAt)
        assertTrue(info.changelog.contains("In-app update engine"))
        assertEquals(download, info.apkUrl)
        assertEquals(36900000L, info.apkSizeBytes)
        assertEquals(hash, info.sha256)
        assertEquals("$repo/releases/tag/v1.2.2", info.htmlUrl)
    }

    @Test
    fun currentOrOlderVersionsDoNotPrompt() {
        for (tag in listOf("1.0.0", "V1.0", "v0.9.9")) {
            assertEquals(
                UpdateCheck.UpdateResult.UpToDate("1.0.0"),
                UpdateCheck.parseRelease(release("", tag), "1.0.0"),
            )
        }
    }

    @Test
    fun rejectsMalformedUnstableAndOverflowVersions() {
        for (tag in listOf("", "v", "v1.0.2-rc1", "1..2", "2/3", "vv2", "2147483648")) {
            assertFalse(UpdateCheck.isNewer(tag, "1.0.0"))
            assertEquals(UpdateCheck.UpdateResult.Malformed, UpdateCheck.parseRelease(release(tag = tag), "1.0.0"))
        }
        for (body in listOf("{}", "[]", "{", """{"tag_name":2}""", release().replace("false", "true"))) {
            assertEquals(UpdateCheck.UpdateResult.Malformed, UpdateCheck.parseRelease(body, "1.0.0"))
        }
    }

    @Test
    fun refusesPageFallbackWrongRepoWrongTagDuplicatesAndInvalidSizes() {
        for (assets in listOf(
            apk.replace(hash, "ab"), apk.replace(hash, "x".repeat(64)),
            apk.replace("digest", "ignored"), apk.replace("sha256:", "md5:"),
            "", "$apk,$apk", apk.replace("Messages.apk", "Messages-debug.apk"),
            apk.replace(download, "$repo/releases/latest"),
            apk.replace(repo, "https://github.com/example/other"),
            apk.replace("v1.2.2", "v1.2.3"),
            apk.replace("36900000", "0"),
            apk.replace("36900000", "157286401"),
        )) {
            assertEquals(UpdateCheck.UpdateResult.Malformed, UpdateCheck.parseRelease(release(assets), "1.0.0"))
        }
    }

    @Test
    fun `formatBytes returns human readable sizes`() {
        assertEquals("500 B", AppUpdateManager.formatBytes(500L))
        assertEquals("1.5 KB", AppUpdateManager.formatBytes(1536L))
        assertEquals("35.2 MB", AppUpdateManager.formatBytes(36909875L))
    }
}
