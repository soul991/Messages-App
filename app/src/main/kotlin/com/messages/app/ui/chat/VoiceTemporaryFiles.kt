package com.messages.app.ui.chat

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Sweep abandoned private recordings once per process before any new recording starts. */
internal object VoiceTemporaryFiles {
    private val mutex = Mutex()
    private var prepared = false

    suspend fun prepare(context: Context): Boolean = mutex.withLock {
        if (prepared) return@withLock true
        val ok = withContext(Dispatchers.IO) { sweep(File(context.cacheDir, "voice")) }
        if (ok) prepared = true
        ok
    }

    internal fun sweep(directory: File): Boolean {
        if (!directory.exists()) return true
        val entries = directory.listFiles() ?: return false
        var success = true
        entries.forEach { file ->
            if (file.isFile && file.name.startsWith("voice_") && file.name.endsWith(".m4a")) {
                if (!file.delete() && file.exists()) success = false
            }
        }
        return success
    }
}
