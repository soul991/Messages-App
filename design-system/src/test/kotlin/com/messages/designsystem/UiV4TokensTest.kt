package com.messages.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiV4TokensTest {
    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + 0.05f
        val y = b.luminance() + 0.05f
        return maxOf(x, y) / minOf(x, y)
    }

    @Test fun accentsAndSentContentStayReadable() {
        assertEquals(Color(0xFF34C759), DesignTokens.Light.Green)
        assertEquals(Color(0xFF30D158), DesignTokens.Dark.Green)
        assertTrue(contrast(DesignTokens.Light.Text, DesignTokens.Light.Surface) >= 3f)
        assertTrue(contrast(DesignTokens.Light.Text, DesignTokens.Light.Green) >= 3f)
        assertEquals(DesignTokens.Light.Green, DesignTokens.SentBubble.LightContainer)
        assertEquals(DesignTokens.Dark.Green, DesignTokens.SentBubble.DarkContainer)
        for ((ink, background) in listOf(
            DesignTokens.SentBubble.LightOnContainer to DesignTokens.SentBubble.LightContainer,
            DesignTokens.SentBubble.DarkOnContainer to DesignTokens.SentBubble.DarkContainer,
            DesignTokens.SentBubble.LightMeta to DesignTokens.SentBubble.LightContainer,
            DesignTokens.SentBubble.DarkMeta to DesignTokens.SentBubble.DarkContainer,
        )) assertTrue(contrast(ink, background) >= 4.5f)
    }

    @Test fun surfaceAndDockTokensAreOpaque() {
        for (color in listOf(DesignTokens.Light.Surface, DesignTokens.Dark.Surface,
            DesignTokens.Light.Dock, DesignTokens.Dark.Dock,
            DesignTokens.Light.SelectedRow, DesignTokens.Dark.SelectedRow,
            CategoryColors.ProtectedContainer, CategoryColors.ProtectedContainerLight)) {
            assertEquals(1f, color.alpha)
        }
        assertTrue(contrast(CategoryColors.Protected, CategoryColors.ProtectedContainer) >= 4.5f)
        assertTrue(contrast(CategoryColors.ProtectedLight, CategoryColors.ProtectedContainerLight) >= 4.5f)
        assertEquals(Color.Black, DesignTokens.Dark.Bg)
        assertEquals(DesignTokens.Light.Surface, FixedLightColorScheme.surfaceContainerHigh)
        assertEquals(DesignTokens.Dark.Surface, FixedDarkColorScheme.surfaceContainerHigh)
        assertEquals(DesignTokens.Light.Text, DesignTokens.DockIconColors.Light.Personal)
        assertEquals(DesignTokens.Light.Text, DesignTokens.DockIconColors.Light.Spam)
        assertEquals(DesignTokens.Dark.Text, DesignTokens.DockIconColors.Dark.Promotional)
        assertEquals(DesignTokens.Dark.Text, DesignTokens.DockIconColors.Dark.Review)
    }
}
