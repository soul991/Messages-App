package com.messages.app.mms

import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class PendingMmsBackupPolicyTest {
    private fun xml(path: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(File(path))

    @Test fun pendingFilesUseOnlyANarrowProviderPathAndAreExcludedFromPlatformBackup() {
        val manifest = xml("src/main/AndroidManifest.xml")
        val app = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("false", app.getAttributeNS("http://schemas.android.com/apk/res/android", "allowBackup"))
        val providers = manifest.getElementsByTagName("provider")
        val provider = (0 until providers.length).map { providers.item(it) as Element }.single {
            it.getAttributeNS("http://schemas.android.com/apk/res/android", "name") == "androidx.core.content.FileProvider"
        }
        assertEquals("false", provider.getAttributeNS("http://schemas.android.com/apk/res/android", "exported"))
        assertEquals("true", provider.getAttributeNS("http://schemas.android.com/apk/res/android", "grantUriPermissions"))
        val receivers = manifest.getElementsByTagName("receiver")
        val callback = (0 until receivers.length).map { receivers.item(it) as Element }.single {
            it.getAttributeNS("http://schemas.android.com/apk/res/android", "name") == ".mms.PrivateMmsDownloadReceiver"
        }
        assertEquals("false", callback.getAttributeNS("http://schemas.android.com/apk/res/android", "exported"))
        val paths = xml("src/main/res/xml/file_paths.xml")
        assertEquals(0, paths.getElementsByTagName("root-path").length)
        val privatePaths = paths.getElementsByTagName("files-path")
        assertEquals(1, privatePaths.length)
        val incoming = privatePaths.item(0) as Element
        assertEquals("incoming_mms", incoming.getAttribute("name"))
        assertEquals("pending_mms/", incoming.getAttribute("path"))
        assertEquals(0, paths.getElementsByTagName("external-path").length)
        assertEquals(0, paths.getElementsByTagName("external-files-path").length)
        assertEquals(0, paths.getElementsByTagName("external-cache-path").length)
        val legacy = xml("src/main/res/xml/backup_rules.xml")
        val legacyExcludes = legacy.getElementsByTagName("exclude")
        assertTrue((0 until legacyExcludes.length).any { (legacyExcludes.item(it) as Element).getAttribute("domain") == "file" })
        assertTrue((0 until legacyExcludes.length).any { (legacyExcludes.item(it) as Element).getAttribute("domain") == "sharedpref" })
        val current = xml("src/main/res/xml/data_extraction_rules.xml")
        for (transport in listOf("cloud-backup", "device-transfer")) {
            val node = current.getElementsByTagName(transport).item(0) as Element
            val excludes = node.getElementsByTagName("exclude")
            assertTrue((0 until excludes.length).any { (excludes.item(it) as Element).getAttribute("domain") == "file" })
            assertTrue((0 until excludes.length).any { (excludes.item(it) as Element).getAttribute("domain") == "sharedpref" })
        }
    }
}
