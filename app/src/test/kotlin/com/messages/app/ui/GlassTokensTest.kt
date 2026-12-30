package com.messages.app.ui

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import com.messages.designsystem.DesignTokens
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassTokensTest {

    private fun assertReadable(ink: Color, surface: Color) {
        val a = ink.luminance() + 0.05
        val b = surface.luminance() + 0.05
        val ratio = maxOf(a, b) / minOf(a, b)
        assertTrue("Expected 4.5:1 on $surface, got $ratio", ratio >= 4.5)
    }

    @Test
    fun glassTextSurvivesExtremeBackdrops() {
        // Worst-case sRGB composites, including the strongest sheen and editor wash.
        // Pixel capture on Android is still required to verify actual GPU output.
        for (dark in listOf(false, true)) {
            val ink = if (dark) DesignTokens.Dark.Text else DesignTokens.Light.Text
            val accent = if (dark) DesignTokens.Dark.Green else DesignTokens.Light.Green
            val backdrop = if (dark) Color.White else Color.Black
            val tints = if (dark) {
                listOf(DesignTokens.Dark.Dock, DesignTokens.LiquidGlass.Dark.PillContainer,
                    DesignTokens.LiquidGlass.Dark.SheetContainer)
            } else {
                listOf(DesignTokens.Light.Dock, DesignTokens.LiquidGlass.Light.PillContainer,
                    DesignTokens.LiquidGlass.Light.SheetContainer)
            }
            tints.forEach { tint ->
                val base = tint.compositeOver(backdrop)
                val surface = if (dark) DesignTokens.LiquidGlass.Dark.SheenTop.compositeOver(base) else base
                assertReadable(ink, surface)
                assertReadable(ink, accent.copy(alpha = 0.08f).compositeOver(surface))
            }
        }
    }

    @Test
    fun solidFallbackIsOpaqueAndReadable() {
        val dark = DesignTokens.LiquidGlass.Dark.PillFallback
        val light = DesignTokens.LiquidGlass.Light.PillFallback
        assertTrue(dark.alpha == 1f && light.alpha == 1f)
        assertReadable(DesignTokens.Dark.Text, dark)
        assertReadable(DesignTokens.Light.Text, light)
    }

    @Test
    fun `top bar has clean transparent background without dark shade or scrim`() {
        org.junit.Assert.assertEquals(
            "Dark top bar must be transparent to remove black bands under header (G4)",
            Color.Transparent,
            DesignTokens.Dark.TopBar,
        )
        org.junit.Assert.assertEquals(
            "Light top bar must be transparent to remove tinted bands under header (G4)",
            Color.Transparent,
            DesignTokens.Light.TopBar,
        )
        org.junit.Assert.assertEquals(
            "Dark top bar border must be transparent to remove hairline divider (G4)",
            Color.Transparent,
            DesignTokens.Dark.TopBarBorder,
        )
        org.junit.Assert.assertEquals(
            "Light top bar border must be transparent to remove hairline divider (G4)",
            Color.Transparent,
            DesignTokens.Light.TopBarBorder,
        )
    }
}
