package com.messages.app.ui.chat

import org.junit.Assert.*
import org.junit.Test

class WipingAudioSourceTest {
    @Test fun readsBoundedChunksAndWipesOnClose() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val source = WipingAudioSource(bytes)
        val target = ByteArray(5)
        assertEquals(4L, source.size)
        assertEquals(2, source.readAt(2, target, 1, 4))
        assertArrayEquals(byteArrayOf(0, 3, 4, 0, 0), target)
        assertEquals(-1, source.readAt(4, target, 0, 1))
        source.close()
        assertArrayEquals(ByteArray(4), bytes)
    }
}
