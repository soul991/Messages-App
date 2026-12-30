package com.messages.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** True when the resolved theme is dark. */
val LocalDarkTheme = staticCompositionLocalOf { false }

/** Theme accent and readable content for sent message bubbles. */
@Immutable
data class SentBubbleColors(
    val container: Color,
    val onContainer: Color,
    val border: Color = Color.Transparent,
)

val LocalSentBubble = staticCompositionLocalOf {
    SentBubbleColors(Color.Unspecified, Color.Unspecified)
}

/**
 * Category palette: icons and badges matching dock icon tokens.
 */
@Immutable
data class CategoryPalette(val tint: Color, val container: Color, val onContainer: Color)

// Semantic palettes for cards, badges, and warnings outside the dock.
private val FraudLight = CategoryPalette(
    tint = Color(0xFFBA1A1A),
    container = Color(0xFFFFDAD6),
    onContainer = Color(0xFF410002),
)
private val FraudDark = CategoryPalette(
    tint = Color(0xFFFFB4AB),
    container = Color(0xFF93000A),
    onContainer = Color(0xFFFFDAD6),
)
private val PromoLight = CategoryPalette(
    tint = DesignTokens.Light.TextMuted,
    container = DesignTokens.Light.Surface,
    onContainer = DesignTokens.Light.Text,
)
private val PromoDark = CategoryPalette(
    tint = DesignTokens.Dark.TextMuted,
    container = DesignTokens.Dark.Surface,
    onContainer = DesignTokens.Dark.Text,
)
private val ProtectedLight = CategoryPalette(
    tint = DesignTokens.Light.Text,
    container = DesignTokens.Light.Surface,
    onContainer = DesignTokens.Light.Text,
)
private val ProtectedDark = CategoryPalette(
    tint = DesignTokens.Dark.Text,
    container = DesignTokens.Dark.Surface,
    onContainer = DesignTokens.Dark.Text,
)
private val ReviewLight = CategoryPalette(
    tint = DesignTokens.Light.TextMuted,
    container = DesignTokens.Light.Surface,
    onContainer = DesignTokens.Light.Text,
)
private val ReviewDark = CategoryPalette(
    tint = DesignTokens.Dark.TextMuted,
    container = DesignTokens.Dark.Surface,
    onContainer = DesignTokens.Dark.Text,
)

/** Theme-aware palette for a message/conversation category. */
@Composable
fun categoryPalette(category: String?): CategoryPalette? {
    val dark = LocalDarkTheme.current
    return when (category) {
        "SPAM", "BLOCKED" -> if (dark) FraudDark else FraudLight
        "PROMOTIONS", "OFFERS" -> if (dark) PromoDark else PromoLight
        "TRANSACTIONS", "PERSONAL", "INBOX" -> if (dark) ProtectedDark else ProtectedLight
        "REVIEW" -> if (dark) ReviewDark else ReviewLight
        else -> null
    }
}

// Neutral category colors for callers outside the dock.
object CategoryColors {
    // Semantic error red: reserved for dangerous/fraud alerts and distinct from dock spam indicator
    val Fraud = Color(0xFFFF453A)
    val FraudLight = Color(0xFFBA1A1A)
    // Neutral translucent surface tints for containers (replacing dock accent tints)
    val FraudContainer = Color(0x24FFFFFF)
    val FraudContainerLight = Color(0x14000000)

    // Neutral text muted and translucent surface tints for non-dock category surfaces
    val Promo = DesignTokens.Dark.TextMuted
    val PromoLight = DesignTokens.Light.TextMuted
    val PromoContainer = Color(0x24FFFFFF)
    val PromoContainerLight = Color(0x14000000)

    val Protected = DesignTokens.Dark.Text
    val ProtectedLight = DesignTokens.Light.Text
    val ProtectedContainer = DesignTokens.Dark.Surface
    val ProtectedContainerLight = DesignTokens.Light.Surface

    val Review = DesignTokens.Dark.TextMuted
    val ReviewLight = DesignTokens.Light.TextMuted
    val ReviewContainer = Color(0x24FFFFFF)
    val ReviewContainerLight = Color(0x14000000)
}

// Fixed Color Schemes mapping tokens/design-tokens.json
val FixedDarkColorScheme: ColorScheme = darkColorScheme(
    primary = DesignTokens.Dark.Green, // #30D158
    onPrimary = DesignTokens.Dark.OnGreen, // #04210E
    primaryContainer = DesignTokens.Dark.Surface,
    onPrimaryContainer = DesignTokens.Dark.Text,
    inversePrimary = DesignTokens.Light.Green,
    surfaceTint = DesignTokens.Dark.Green,

    secondary = DesignTokens.Dark.TextMuted, // #8E8E93
    onSecondary = DesignTokens.Dark.Bg,
    secondaryContainer = DesignTokens.Dark.Surface,
    onSecondaryContainer = DesignTokens.Dark.Text,

    tertiary = DesignTokens.Dark.Green,
    onTertiary = DesignTokens.Dark.OnGreen,
    tertiaryContainer = DesignTokens.Dark.Surface,
    onTertiaryContainer = DesignTokens.Dark.Text,

    background = DesignTokens.Dark.Bg, // #000000
    onBackground = DesignTokens.Dark.Text, // #F2F2F4
    surface = DesignTokens.Dark.Surface, // #121214
    onSurface = DesignTokens.Dark.Text, // #F2F2F4
    surfaceVariant = DesignTokens.Dark.Surface, // #121214
    onSurfaceVariant = DesignTokens.Dark.TextMuted, // #8E8E93
    outline = DesignTokens.Dark.TextMuted, // #8E8E93 (WCAG AA >= 4.5:1 against black and surface)
    outlineVariant = DesignTokens.Dark.Hairline, // #1F1F23
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),

    surfaceContainerLowest = DesignTokens.Dark.Bg, // #000000
    surfaceContainerLow = DesignTokens.Dark.Surface, // #121214
    surfaceContainer = DesignTokens.Dark.Surface, // #121214
    surfaceContainerHigh = DesignTokens.Dark.Surface,
    surfaceContainerHighest = DesignTokens.Dark.Surface,
)

val FixedLightColorScheme: ColorScheme = lightColorScheme(
    primary = DesignTokens.Light.Green, // #34C759
    onPrimary = DesignTokens.Light.OnGreen, // #101A12
    primaryContainer = DesignTokens.Light.Surface,
    onPrimaryContainer = DesignTokens.Light.Text,
    inversePrimary = DesignTokens.Dark.Green,
    surfaceTint = DesignTokens.Light.Green,

    secondary = DesignTokens.Light.TextMuted, // #46544A
    onSecondary = DesignTokens.Light.Surface,
    secondaryContainer = DesignTokens.Light.Surface,
    onSecondaryContainer = DesignTokens.Light.Text,

    tertiary = DesignTokens.Light.Green,
    onTertiary = DesignTokens.Light.OnGreen,
    tertiaryContainer = DesignTokens.Light.Surface,
    onTertiaryContainer = DesignTokens.Light.Text,

    background = DesignTokens.Light.Bg, // #FFFFFF
    onBackground = DesignTokens.Light.Text, // #152018
    surface = DesignTokens.Light.Surface, // #F0F4F0
    onSurface = DesignTokens.Light.Text, // #152018
    surfaceVariant = DesignTokens.Light.Bg, // #FFFFFF
    onSurfaceVariant = DesignTokens.Light.TextMuted, // #46544A
    outline = DesignTokens.Light.TextMuted, // #46544A (WCAG AA >= 4.5:1 against white and surface)
    outlineVariant = DesignTokens.Light.Hairline, // #E6E6E1
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),

    surfaceContainerLowest = DesignTokens.Light.Surface, // #FFFFFF
    surfaceContainerLow = DesignTokens.Light.Bg, // #FFFFFF
    surfaceContainer = DesignTokens.Light.Surface, // #FFFFFF
    surfaceContainerHigh = DesignTokens.Light.Surface,
    surfaceContainerHighest = DesignTokens.Light.Surface,
)

// Semantic accessors matching design-tokens.json
val ColorScheme.hairline: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.Hairline else DesignTokens.Light.Hairline

val ColorScheme.greenText: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.Text else DesignTokens.Light.Text

val ColorScheme.selectedRow: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.SelectedRow else DesignTokens.Light.SelectedRow

val ColorScheme.textMuted: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.TextMuted else DesignTokens.Light.TextMuted

val ColorScheme.groupCard: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.Surface else DesignTokens.Light.Surface

val ColorScheme.dockBackground: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.Dock else DesignTokens.Light.Dock

val ColorScheme.dockBorder: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.DockBorder else DesignTokens.Light.DockBorder

val ColorScheme.dockActivePill: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.DockActivePill else DesignTokens.Light.DockActivePill

val ColorScheme.topBarBackground: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.TopBar else DesignTokens.Light.TopBar

val ColorScheme.topBarBorder: Color
    get() = if (surface.luminance() < 0.5f) DesignTokens.Dark.TopBarBorder else DesignTokens.Light.TopBarBorder

fun dockIconColor(category: String, isDark: Boolean): Color =
    if (isDark) DesignTokens.Dark.Text else DesignTokens.Light.Text

/** Tokens for visible switch states across light and dark modes. */
object AppSwitchTokens {
    // Dark mode: visible track on dark surfaces, bright distinct thumb
    val DarkTrack = Color(0xFF39393D)
    val DarkThumb = Color(0xFFE5E5EA)
    val DarkBorder = Color(0xFFC2CAC4)

    // Light mode: visible light gray track on light surfaces, distinct thumb and soft >= 3:1 border
    val LightTrack = Color(0xFFE5E5EA)
    val LightThumb = Color(0xFF767680)
    val LightBorder = Color(0xFF7A837C) // 3.91:1 vs #FFFFFF, 3.52:1 vs #F0F4F0, 3.12:1 vs #E5E5EA

    // The disabled row already uses Disabled*Surface. Give the switch a distinct track.
    val DisabledDarkTrack = Color(0xFF68746B)
    val DisabledLightTrack = Color(0xFF737D76)
    val DisabledDarkSurface = Color(0xFF151A16)
    val DisabledDarkContent = Color(0xFFA4B0A6)
    val DisabledLightSurface = Color(0xFFE2E6E2)
    val DisabledLightContent = Color(0xFF59635B)
}

/** Standard SwitchColors ensuring off switches remain clearly visible in both light and dark themes. */
@Composable
fun appSwitchColors(): SwitchColors {
    val isDark = LocalDarkTheme.current
    return SwitchDefaults.colors(
        checkedThumbColor = if (isDark) Color(0xFF101A12) else Color.White,
        checkedTrackColor = if (isDark) DesignTokens.Dark.Green else DesignTokens.Light.Green,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = if (isDark) AppSwitchTokens.DarkThumb else AppSwitchTokens.LightThumb,
        uncheckedTrackColor = if (isDark) AppSwitchTokens.DarkTrack else AppSwitchTokens.LightTrack,
        uncheckedBorderColor = if (isDark) AppSwitchTokens.DarkBorder else AppSwitchTokens.LightBorder,
        disabledCheckedThumbColor = if (isDark) Color.Black else Color.White,
        disabledCheckedTrackColor = if (isDark) AppSwitchTokens.DisabledDarkTrack else AppSwitchTokens.DisabledLightTrack,
        disabledCheckedBorderColor = if (isDark) AppSwitchTokens.DisabledDarkTrack else AppSwitchTokens.DisabledLightTrack,
        disabledUncheckedThumbColor = if (isDark) Color.Black else Color.White,
        disabledUncheckedTrackColor = if (isDark) AppSwitchTokens.DisabledDarkTrack else AppSwitchTokens.DisabledLightTrack,
        disabledUncheckedBorderColor = if (isDark) AppSwitchTokens.DisabledDarkTrack else AppSwitchTokens.DisabledLightTrack,
    )
}

val InterFontFamily = FontFamily(Font(R.font.inter_variable))

private val MessagesTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = InterFontFamily),
        displayMedium = base.displayMedium.copy(fontFamily = InterFontFamily),
        displaySmall = base.displaySmall.copy(fontFamily = InterFontFamily),
        headlineLarge = base.headlineLarge.copy(
            fontFamily = InterFontFamily,
            fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp,
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = InterFontFamily,
            fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp,
        ),
        headlineSmall = base.headlineSmall.copy(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
        ),
        titleLarge = base.titleLarge.copy(
            fontFamily = InterFontFamily,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp,
        ),
        titleMedium = base.titleMedium.copy(
            fontFamily = InterFontFamily,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp,
        ),
        titleSmall = base.titleSmall.copy(fontFamily = InterFontFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = InterFontFamily, fontSize = 15.sp, letterSpacing = 0.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = InterFontFamily, fontSize = 15.sp, letterSpacing = 0.sp),
        bodySmall = base.bodySmall.copy(
            fontFamily = InterFontFamily,
            fontSize = 13.sp,
            letterSpacing = 0.sp,
            fontFeatureSettings = "tnum",
        ),
        labelLarge = base.labelLarge.copy(
            fontFamily = InterFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp,
        ),
        labelMedium = base.labelMedium.copy(
            fontFamily = InterFontFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp,
            fontFeatureSettings = "tnum",
        ),
        labelSmall = base.labelSmall.copy(
            fontFamily = InterFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp,
            fontFeatureSettings = "tnum",
        ),
    )
}

@Composable
fun MessagesTheme(
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val appearance = rememberAppearance()
    val dark = darkTheme ?: appearance.mode.isDark(isSystemInDarkTheme())
    val scheme = if (dark) FixedDarkColorScheme else FixedLightColorScheme
    CompositionLocalProvider(
        LocalDarkTheme provides dark,
        LocalAppearance provides appearance,
        LocalLiveGlass provides false,
        LocalSentBubble provides SentBubbleColors(
            container = if (dark) DesignTokens.SentBubble.DarkContainer else DesignTokens.SentBubble.LightContainer,
            onContainer = if (dark) DesignTokens.SentBubble.DarkOnContainer else DesignTokens.SentBubble.LightOnContainer,
            border = if (dark) DesignTokens.SentBubble.DarkBorder else DesignTokens.SentBubble.LightBorder,
        ),
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = MessagesTypography,
            shapes = MessagesShapes,
            content = content,
        )
    }
}
