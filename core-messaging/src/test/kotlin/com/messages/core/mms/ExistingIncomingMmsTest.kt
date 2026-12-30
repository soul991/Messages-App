package com.messages.core.mms

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class RetryProbeProvider : ContentProvider() {
    data class Part(val id: Long, val mime: String, val name: String?, val text: String?, val bytes: ByteArray?)
    val ids = mutableListOf<Long>()
    val parts = mutableListOf<Part>()
    var sender = "+15550001111"
    var threadId = 7L
    var box = Telephony.Mms.MESSAGE_BOX_INBOX
    var unavailable = false
    var writes = 0
    private val transactions = mutableMapOf<Long, String>()
    override fun onCreate() = true
    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        writes++
        val data = values ?: return null
        val path = uri.pathSegments
        return when {
            path == listOf("inbox") -> {
                val id = (ids.maxOrNull() ?: 40L) + 1
                ids += id
                transactions[id] = data.getAsString(Telephony.Mms.TRANSACTION_ID)
                threadId = data.getAsLong(Telephony.Mms.THREAD_ID)
                box = data.getAsInteger(Telephony.Mms.MESSAGE_BOX)
                Uri.parse("content://mms/$id")
            }
            path.size == 2 && path[1] == "part" -> {
                val id = (parts.maxOfOrNull { it.id } ?: 0L) + 1
                parts += Part(id, data.getAsString(Telephony.Mms.Part.CONTENT_TYPE),
                    data.getAsString(Telephony.Mms.Part.NAME), data.getAsString(Telephony.Mms.Part.TEXT), null)
                Uri.parse("content://mms/part/$id")
            }
            path.size == 2 && path[1] == "addr" -> {
                sender = data.getAsString(Telephony.Mms.Addr.ADDRESS)
                Uri.parse("content://mms/${path[0]}/addr/1")
            }
            else -> null
        }
    }
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int { writes++; return 0 }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int { writes++; return 0 }
    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        if (unavailable) return null
        val cols = projection ?: return null
        val result = MatrixCursor(cols)
        val path = uri.pathSegments
        when {
            path.isEmpty() -> ids.filter { (transactions[it] ?: "invented-tx") == selectionArgs?.firstOrNull() }.forEach { id ->
                result.addRow(cols.map { col -> when (col) {
                    Telephony.Mms._ID -> id
                    Telephony.Mms.TRANSACTION_ID -> transactions[id] ?: "invented-tx"
                    Telephony.Mms.THREAD_ID -> threadId
                    Telephony.Mms.MESSAGE_BOX -> box
                    Telephony.Mms.MESSAGE_TYPE -> 132
                    else -> null
                } }.toTypedArray())
            }
            path.size == 2 && path[1] == "addr" -> result.addRow(cols.map { col -> when (col) {
                Telephony.Mms.Addr.ADDRESS -> sender
                Telephony.Mms.Addr.TYPE -> 137
                else -> null
            } }.toTypedArray())
            path.size == 2 && path[1] == "part" -> parts.forEach { part ->
                result.addRow(cols.map { col -> when (col) {
                    Telephony.Mms.Part._ID -> part.id
                    Telephony.Mms.Part.CONTENT_TYPE -> part.mime
                    Telephony.Mms.Part.NAME -> part.name
                    Telephony.Mms.Part.TEXT -> part.text
                    else -> null
                } }.toTypedArray())
            }
            else -> return null
        }
        return result
    }

}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExistingIncomingMmsTest {
    private lateinit var context: Context
    private lateinit var provider: RetryProbeProvider
    private val attachment = MmsPduParser.Attachment("audio/mp4", "clip.m4a", byteArrayOf(1, 2, 3))

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        provider = Robolectric.buildContentProvider(RetryProbeProvider::class.java).create("mms").get()
    }

    private fun inspect() = ExistingIncomingMms.inspect(context, "invented-tx", 7, "+15550001111", "invented body", listOf(attachment)) { uri, limit ->
        provider.parts.firstOrNull { it.id == uri.lastPathSegment?.toLongOrNull() }?.bytes
            ?.takeIf { it.size <= limit }?.clone()
    }

    @Test fun absentIsDistinguishedFromAProviderFailure() {
        assertEquals(ExistingIncomingMms.Result.Absent, inspect())
        provider.unavailable = true
        assertEquals(ExistingIncomingMms.Result.Indeterminate, inspect())
        assertEquals(0, provider.writes)
    }

    @Test fun completeRowCanBeRecognizedButPartialAndAmbiguousRowsCannot() {
        provider.ids += 42
        provider.parts += RetryProbeProvider.Part(1, "text/plain", null, "invented body", null)
        assertEquals(ExistingIncomingMms.Result.Indeterminate, inspect())
        provider.parts += RetryProbeProvider.Part(2, "audio/mp4", "clip.m4a", null, byteArrayOf(1, 2, 3))
        assertEquals(ExistingIncomingMms.Result.Complete(42), inspect())
        provider.parts[1] = provider.parts[1].copy(bytes = byteArrayOf(1, 2, 4))
        assertEquals(ExistingIncomingMms.Result.Indeterminate, inspect())
        provider.parts[1] = provider.parts[1].copy(bytes = byteArrayOf(1, 2, 3))
        provider.sender = "+15550002222"
        assertEquals(ExistingIncomingMms.Result.Indeterminate, inspect())
        provider.sender = "+15550001111"
        provider.threadId = 8L
        assertEquals(ExistingIncomingMms.Result.Indeterminate, inspect())
        provider.threadId = 7L
        provider.box = Telephony.Mms.MESSAGE_BOX_SENT
        assertEquals(ExistingIncomingMms.Result.Indeterminate, inspect())
        provider.box = Telephony.Mms.MESSAGE_BOX_INBOX
        provider.ids += 43
        assertEquals(ExistingIncomingMms.Result.Indeterminate, inspect())
        assertEquals(0, provider.writes)
    }
}
