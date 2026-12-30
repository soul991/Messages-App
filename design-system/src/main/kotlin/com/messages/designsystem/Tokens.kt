package com.messages.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design Tokens for the Messages app redesign.
 * Source of truth: tokens/design-tokens.json
 */
object DesignTokens {

    object Dark {
        val Bg = Color(0xFF000000)
        val Surface = Color(0xFF1A201B)
        val Hairline = Color(0xFF1F1F23)
        val Text = Color(0xFFF5F7F5)
        val TextMuted = Color(0xFFC2CAC4)
        val Green = Color(0xFF30D158)
        val GreenTint16 = Color(0x2930D158) // rgba(48,209,88,0.16)
        val OnGreen = Color(0xFF101A12)
        val Dock = Color(0xFF1A201B)
        val DockBorder = Color(0x1FFFFFFF) // rgba(255,255,255,0.12)
        val DockActivePill = Color(0x17FFFFFF) // rgba(255,255,255,0.09)
        val SelectedRow = Surface
        val TopBar = Color.Transparent // G4: clean top bar without dark tint
        val TopBarBorder = Color.Transparent // G4: no dividing hairline under header
    }

    object Light {
        val Bg = Color(0xFFFFFFFF)
        val Surface = Color(0xFFF0F4F0)
        val Hairline = Color(0xFFE6E6E1)
        val Text = Color(0xFF152018)
        val TextMuted = Color(0xFF46544A)
        val Green = Color(0xFF34C759)
        val GreenText = Color(0xFF152018)
        val OnGreen = Color(0xFF101A12)
        val Dock = Color(0xFFFFFFFF)
        val FocusAccent = Color(0xFF1E8E3E) // >= 3.7:1 on Light Surface (#F0F4F0), >= 4.2:1 on White (#FFFFFF)
        val DockBorder = Color(0x14000000) // rgba(0,0,0,0.08)
        val DockActivePill = Color(0x0F000000) // rgba(0,0,0,0.06)
        val SelectedRow = Surface
        val TopBar = Color.Transparent // G4: clean top bar without tinted band
        val TopBarBorder = Color.Transparent // G4: no dividing hairline under header
    }

    /** Neutral dock icon colors. The selected tab supplies on-accent ink. */
    object DockIconColors {
        object Dark {
            val Personal = DesignTokens.Dark.Text
            val Promotional = DesignTokens.Dark.Text
            val Spam = DesignTokens.Dark.Text
            val Review = DesignTokens.Dark.Text
        }
        object Light {
            val Personal = DesignTokens.Light.Text
            val Promotional = DesignTokens.Light.Text
            val Spam = DesignTokens.Light.Text
            val Review = DesignTokens.Light.Text
        }
    }

    object SummaryCards {
        object Credit {
            val Fill = Color(0x1A30D158) // rgba(48,209,88,0.10)
            val Border = Color(0x4730D158) // rgba(48,209,88,0.28)
            val Text = Color(0xFF6EE7A0)
            val BadgeFill = Color(0x1F30D158) // rgba(48,209,88,0.12)
            val BadgeBorder = Color(0x6630D158) // rgba(48,209,88,0.40)
        }
        object Debit {
            val Fill = Color(0x1AFF453A) // rgba(255,69,58,0.10)
            val Border = Color(0x47FF453A) // rgba(255,69,58,0.28)
            val Text = Color(0xFFFF8A80)
            val BadgeFill = Color(0x1FFF453A) // rgba(255,69,58,0.12)
            val BadgeBorder = Color(0x66FF453A) // rgba(255,69,58,0.40)
        }
        object Neutral {
            val DarkFill = Color(0x12FFFFFF)
            val LightFill = Color(0x0A000000)
            val DarkBorder = Color(0x24FFFFFF)
            val LightBorder = Color(0x14000000)
        }
        val Blur = 20.dp
    }

    object DatePill {
        val DarkFill = Color(0x12FFFFFF) // rgba(255,255,255,0.07) matching Thread.html
        val LightFill = Color(0xD9FFFFFF)
    }

    object Monogram {
        val Bg = Color(0xFF161618)
        val Border = Color(0xFF28282C)
        val Text = Color(0xFF8E8E93)
    }

    object VerifiedBadge {
        // Trust chrome blue: fixed across themes (AA on both dark and light surfaces)
        val Blue = Color(0xFF1A73E8)
    }

    object TextSelection {
        val Highlight = Color(0x4D30D158) // rgba(48,209,88,.30) matching TextSelect.html
        val LoupeSurface = Color(0xFF1C1C1F) // Loupe dark surface from TextSelect.html
        val LoupeBorder = Color(0x24FFFFFF) // Loupe border rgba(255,255,255,0.14)
    }

    /** Sent bubbles use the theme accent with dark, readable content. */
    object SentBubble {
        val DarkContainer = Color(0xFF30D158)
        val DarkOnContainer = Color(0xFF101A12)
        val DarkBorder = Color.Transparent
        val DarkMeta = Color(0xFF101A12)
        val DarkReadTick = Color(0xFF101A12)

        val LightContainer = Color(0xFF34C759)
        val LightOnContainer = Color(0xFF101A12)
        val LightBorder = Color.Transparent
        val LightMeta = Color(0xFF101A12)
        val LightReadTick = Color(0xFF101A12)
    }

    /**
     * macOS / WhatsApp-Mac inspired Liquid Glass materiality tokens:
     * layered translucency, directional specular top catch-light, and floating inner groups.
     */
    object LiquidGlass {
        val BlurRadius = 24.dp

        object Dark {
            val SheetContainer = Color(0xB3000000)
            val SheetGroup = Color(0xF0303034)
            val PillContainer = Color(0xAD000000)
            val PillFallback = Color(0xFF151517)
            val RimTop = Color(0x42FFFFFF)
            val RimMid = Color(0x18FFFFFF)
            val RimBottom = Color(0x0DFFFFFF)
            val SheenTop = Color(0x08FFFFFF)
            val SheenBottom = Color(0x03FFFFFF)
            val Divider = Color(0x2EFFFFFF)
            val SwipeNeutral = Color(0xD9323236)
            val SwipeNeutralContent = Color(0xFFF2F2F4)
            val Destructive = Color(0xFFFB5061)
        }

        object Light {
            val SheetContainer = Color(0xA6FFFFFF)
            val SheetGroup = Color(0xFFFFFFFF)
            val PillContainer = Color(0x92FFFFFF)
            val PillFallback = Color(0xFFFFFFFF)
            val RimTop = Color(0xE6FFFFFF)
            val RimMid = Color(0x1A000000)
            val RimBottom = Color(0x14000000)
            val SheenTop = Color(0x20FFFFFF)
            val SheenBottom = Color(0x0DFFFFFF)
            val Divider = Color(0x14000000)
            val SwipeNeutral = Color(0xE6E5E5EA)
            val SwipeNeutralContent = Color(0xFF111113)
            val Destructive = Color(0xFFE53935)
        }
    }

    object Dimensions {
        val RowHeight = 82.dp
        val Avatar = 52.dp
        val Fab = 48.dp
        val DockHeight = 64.dp
        val DockRadius = 32.dp
        val DockInset = 16.dp
        val DockBottom = 24.dp
        val CardRadius = 20.dp
        val BubbleRadius = 20.dp
        val SearchHeight = 40.dp
        val TitleSize = 30.sp
        val RowTitle = 16.sp
        val Preview = 14.sp
        val Time = 12.sp
    }
}
