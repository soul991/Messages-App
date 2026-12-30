package com.messages.core.backup

import java.io.File
import java.util.Base64

/** Allocate exclusively, never reusing a path derived from archive metadata. */
internal object RestoredMedia {
    fun write(dir: File, name: String, encoded: String): File {
        val bytes = Base64.getDecoder().decode(encoded)
        check(dir.isDirectory || dir.mkdirs() || dir.isDirectory)
        // Only a short extension survives. No path or timestamp from the archive.
        val suffix = name.substringAfterLast('.', "").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,12}")) }
        val file = File.createTempFile("restored_", "." + (suffix ?: "bin"), dir)
        try {
            file.writeBytes(bytes)
            return file
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }
}
