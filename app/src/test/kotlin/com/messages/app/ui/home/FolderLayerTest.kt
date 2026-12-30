package com.messages.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderLayerTest {
    @Test
    fun onlyCurrentListIsInteractiveAndTagged() {
        val mounted = DOCK_FOLDERS + "BLOCKED"
        for (current in mounted) {
            assertEquals(listOf(current), mounted.filter { folderIsInteractive(it, current, false) })
            assertTrue(mounted.none { folderIsInteractive(it, current, true) })
        }
    }

    @Test
    fun everyHopMirrorsInRtlAndTravelsOneSixthOfTheWidth() {
        val folders = listOf("INBOX", "PROMOTIONS", "SPAM", "REVIEW", "BLOCKED")
        folders.forEachIndexed { i, from ->
            folders.forEachIndexed { j, to ->
                if (i != j) {
                    val sign = if (i < j) 1f else -1f
                    assertEquals(sign, folderDirection(from, to, false), 0f)
                    assertEquals(-sign, folderDirection(from, to, true), 0f)
                    val incoming = FolderLayer(false)
                    val outgoing = FolderLayer(true)
                    val enter = requireNotNull(incoming.move(true, sign))
                    val exit = requireNotNull(outgoing.move(false, sign))
                    for (progress in listOf(0f, .25f, .5f, 1f)) {
                        enter(progress)
                        exit(progress)
                        assertEquals(1f, incoming.opacity + outgoing.opacity, .0001f)
                        assertEquals(sign * (1f - progress) / 6f, incoming.offset, .0001f)
                        assertEquals(-sign * progress / 6f, outgoing.offset, .0001f)
                    }
                    assertTrue(incoming.visible)
                    assertFalse(outgoing.visible)
                    assertNull(outgoing.move(false, sign))
                }
            }
        }
    }

    @Test
    fun outgoingListParksBeforeTheIncomingSlideFinishes() {
        val incoming = FolderLayer(false)
        val outgoing = FolderLayer(true)
        requireNotNull(incoming.move(true, 1f))(.6f)
        requireNotNull(outgoing.move(false, 1f))(.6f)
        assertFalse(outgoing.visible)
        assertEquals(1f, incoming.opacity, 0f)
        assertTrue(incoming.offset > 0f)
    }

    @Test
    fun reversalStartsAtTheCurrentPose() {
        val layer = FolderLayer(true)
        requireNotNull(layer.move(false, 1f))(.4f)
        val offset = layer.offset
        val opacity = layer.opacity
        val reverse = requireNotNull(layer.move(true, -1f))
        reverse(0f)
        assertEquals(offset, layer.offset, 0f)
        assertEquals(opacity, layer.opacity, 0f)
        reverse(1f)
        assertEquals(0f, layer.offset, 0f)
        assertEquals(1f, layer.opacity, 0f)
    }
}
