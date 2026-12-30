/*
 * Sovra design tokens, ported from the Sovra Harness design system
 * (`crates/sovra-ui/src/design/palette.rs` and `tokens.rs`) by way of the Expo app's
 * `src/theme/tokens.ts`. Raw colours live only here. Mobile adaptations: 48 dp minimum
 * touch targets, Material 3 expressive tonal surfaces, and clear optical type hierarchy.
 */
package ai.sovra.remote.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private object Brand {
    val violet = Color(0xFF7C3AED)
    val violetDeep = Color(0xFF6D28D9)
    val violetLight = Color(0xFF9F67FF)
    val lilac = Color(0xFFB98CF0)
    /** Slightly deeper than brand indigo so white labels pass 4.5:1. */
    val indigoFill = Color(0xFF5566E6)
    /** The dark theme's canvas, which the dark tiles are mixed over. */
    val night = Color(0xFF131118)
}

/** The colours of a small coloured tile (a kind of file, an icon in a list): its ground and what is drawn on it. */
@Immutable
data class TileTone(val fill: Color, val ink: Color)

/**
 * One tone per hue, always in this order: violet, sky, green, amber, pink, teal, neutral. The
 * same as the desktop's `tiles.categories`. The ground is opaque, so a tile looks the same on
 * any surface, and every ink reads at 4.5:1 or better on its own ground (`ThemeTest`).
 */
private fun tileTones(dark: Boolean): List<TileTone> = listOf(
    Triple(Color(0xFF7C3AED), Color(0xFF6D28D9), Color(0xFFC4B5FD)),
    Triple(Color(0xFF0EA5E9), Color(0xFF075985), Color(0xFF7DD3FC)),
    Triple(Color(0xFF22C55E), Color(0xFF166534), Color(0xFF86EFAC)),
    Triple(Color(0xFFF59E0B), Color(0xFF92400E), Color(0xFFFCD34D)),
    Triple(Color(0xFFF472B6), Color(0xFF9D174D), Color(0xFFF9A8D4)),
    Triple(Color(0xFF14B8A6), Color(0xFF115E59), Color(0xFF5EEAD4)),
    Triple(Color(0xFF64748B), Color(0xFF334155), Color(0xFFCBD5E1)),
).map { (hue, lightInk, darkInk) ->
    if (dark) TileTone(mixed(hue, 0.20f, Brand.night), darkInk) else TileTone(mixed(hue, 0.13f, Color.White), lightInk)
}

/** [share] of one colour over another, as one opaque colour. */
private fun mixed(top: Color, share: Float, under: Color) = Color(
    red = under.red + (top.red - under.red) * share,
    green = under.green + (top.green - under.green) * share,
    blue = under.blue + (top.blue - under.blue) * share,
)

@Immutable
data class Palette(
    val dark: Boolean,
    val canvas: Color,
    val surface: Color,
    val hover: Color,
    val text: Color,
    val secondaryText: Color,
    val mutedText: Color,
    val link: Color,
    val border: Color,
    val controlBorder: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
    val ring: Color,
    val primary: Color,
    val primaryForeground: Color,
    val selection: Color,
    val composerBackground: Color,
    val composerBorder: Color,
    val composerFocusBorder: Color,
    val sendReadyBackground: Color,
    val sendReadyForeground: Color,
    val stopBackground: Color,
    val userBubble: Color,
    val codeBackground: Color,
    val surfaceContainerLowest: Color = surface,
    val surfaceContainerLow: Color = surface,
    val surfaceContainerHigh: Color = hover,
    val surfaceContainerHighest: Color = hover,
    val hairline: Color = border,
    val shadowColor: Color = Color.Black.copy(alpha = 0.08f),
) {
    /** 102° violet → indigo, the desktop's `button_primary`. */
    val primaryGradient: Brush = Brush.horizontalGradient(listOf(Brand.violet, Brand.indigoFill))

    /** Tones for small coloured tiles: violet, sky, green, amber, pink, teal, neutral. */
    val tiles: List<TileTone> = tileTones(dark)

    /** The lines of a change, the desktop's `DiffTokens`. */
    val addedText: Color get() = if (dark) Color(0xFF86EFAC) else Color(0xFF15803D)
    val removedText: Color get() = if (dark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
    val addedBackground: Color get() = success.copy(alpha = if (dark) 0.16f else 0.12f)
    val removedBackground: Color get() = danger.copy(alpha = if (dark) 0.16f else 0.10f)

    /** The camera screen is always dark, whatever the appearance. */
    val scannerBackground: Color get() = Color.Black
    val scannerText: Color get() = Color.White
}

val DarkPalette = Palette(
    dark = true,
    canvas = Color(0xFF111216), surface = Color(0xFF1B1C22), hover = Color(0xFF262730),
    text = Color(0xFFEFF0F5), secondaryText = Color(0xFFB5B6C3), mutedText = Color(0xFFA0A2B2), link = Brand.lilac,
    border = Color.White.copy(alpha = 0.12f), controlBorder = Color(0xFF7D7F91),
    danger = Color(0xFFEF4444), success = Color(0xFF22C55E), warning = Color(0xFFF59E0B),
    ring = Brand.violetLight, primary = Brand.violet, primaryForeground = Color.White,
    selection = Brand.violet.copy(alpha = 0.24f),
    composerBackground = Color(0xFF1B1C22), composerBorder = Color.White.copy(alpha = 0.12f), composerFocusBorder = Brand.violet.copy(alpha = 0.6f),
    sendReadyBackground = Color.White, sendReadyForeground = Color(0xFF0A0A0F), stopBackground = Color(0xFFDC2626),
    userBubble = Color(0xFF262730), codeBackground = Color(0xFF0B0C0F),
    surfaceContainerLowest = Color(0xFF0C0D11),
    surfaceContainerLow = Color(0xFF17181E),
    surfaceContainerHigh = Color(0xFF23242D),
    surfaceContainerHighest = Color(0xFF2C2E38),
    hairline = Color.White.copy(alpha = 0.08f),
    shadowColor = Color.Black.copy(alpha = 0.32f),
)

val LightPalette = Palette(
    dark = false,
    canvas = Color(0xFFFCFCFE), surface = Color.White, hover = Color(0xFFEFEFF5),
    text = Color(0xFF22232C), secondaryText = Color(0xFF595B6B), mutedText = Color(0xFF666878), link = Brand.violetDeep,
    border = Brand.violet.copy(alpha = 0.10f), controlBorder = Color(0xFF868798),
    danger = Color(0xFFDC2626), success = Color(0xFF15803D), warning = Color(0xFFB45309),
    ring = Brand.violetDeep, primary = Brand.violet, primaryForeground = Color.White,
    selection = Brand.violet.copy(alpha = 0.10f),
    composerBackground = Color.White, composerBorder = Color(0x294C1D95), composerFocusBorder = Brand.violet.copy(alpha = 0.6f),
    sendReadyBackground = Color(0xFF0A0A0F), sendReadyForeground = Color.White, stopBackground = Color(0xFFDC2626),
    userBubble = Color(0xFFEFEFF5), codeBackground = Color(0xFFF4F4F8),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F5FA),
    surfaceContainerHigh = Color(0xFFECECF3),
    surfaceContainerHighest = Color(0xFFE3E3EC),
    hairline = Brand.violet.copy(alpha = 0.08f),
    shadowColor = Color(0xFF2E1065).copy(alpha = 0.08f),
)

/** 2/4/6/8/16/24/32 — the desktop `SpaceTokens`. */
object Space {
    val hair = 2.dp
    val compact = 4.dp
    val snug = 6.dp
    val small = 8.dp
    val medium = 16.dp
    val large = 24.dp
    val extra = 32.dp
}

/** Expressive rounded corners while preserving legacy token names. */
object Radius {
    val small = 6.dp
    val button = 10.dp
    val control = 14.dp
    val panel = 18.dp
    val card = 20.dp
    val sheet = 24.dp
    val pill = 999.dp
}

object Layout {
    /** Android accessibility minimum touch target. */
    val control = 48.dp
    /** Android's own minimum, kept as an alias for screens that name it explicitly. */
    val touch = 48.dp
    val compactControl = 36.dp
    /** Widest a column of text and controls grows on tablets, foldables and landscape. */
    val readable = 640.dp
    val navigationRail = 88.dp
    val history = 280.dp
    val conversationMinimum = 480.dp
    /** From this width (dp) the tabs move to a side rail. */
    const val WIDE = 600
}

/** Optical type hierarchy: distinct roles for page titles, sections, body copy and labels. */
object Type {
    val display = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    val pageTitle = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    val title = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
    val sectionTitle = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp)
    val label = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp)
    val navigation = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp)
    val caption = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.15.sp)
}

val LocalPalette = staticCompositionLocalOf { DarkPalette }

@Composable
fun SovraTheme(appearance: ai.sovra.remote.data.Appearance, content: @Composable () -> Unit) {
    val dark = when (appearance) {
        ai.sovra.remote.data.Appearance.System -> isSystemInDarkTheme()
        ai.sovra.remote.data.Appearance.Dark -> true
        ai.sovra.remote.data.Appearance.Light -> false
    }
    val palette = if (dark) DarkPalette else LightPalette
    // Status and navigation bar icons follow the app's appearance, not only the system's.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = palette.primary,
        onPrimary = palette.primaryForeground,
        primaryContainer = palette.selection,
        onPrimaryContainer = palette.text,
        secondary = palette.link,
        onSecondary = palette.primaryForeground,
        secondaryContainer = palette.surfaceContainerHigh,
        onSecondaryContainer = palette.text,
        tertiary = palette.warning,
        onTertiary = palette.primaryForeground,
        background = palette.canvas,
        onBackground = palette.text,
        surface = palette.surface,
        onSurface = palette.text,
        surfaceVariant = palette.surfaceContainerLow,
        onSurfaceVariant = palette.secondaryText,
        surfaceContainerLowest = palette.surfaceContainerLowest,
        surfaceContainerLow = palette.surfaceContainerLow,
        surfaceContainer = palette.surface,
        surfaceContainerHigh = palette.surfaceContainerHigh,
        surfaceContainerHighest = palette.surfaceContainerHighest,
        error = palette.danger,
        onError = palette.primaryForeground,
        errorContainer = palette.removedBackground,
        onErrorContainer = palette.removedText,
        outline = palette.controlBorder,
        outlineVariant = palette.hairline,
        scrim = Color.Black.copy(alpha = 0.5f),
    )
    val typography = Typography(
        displayLarge = Type.display,
        displayMedium = Type.pageTitle,
        displaySmall = Type.title,
        headlineLarge = Type.pageTitle,
        headlineMedium = Type.title,
        headlineSmall = Type.sectionTitle,
        titleLarge = Type.title,
        titleMedium = Type.sectionTitle,
        titleSmall = Type.label,
        bodyLarge = Type.body,
        bodyMedium = Type.body,
        bodySmall = Type.caption,
        labelLarge = Type.label,
        labelMedium = Type.navigation,
        labelSmall = Type.caption,
    )
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(Radius.small),
        small = RoundedCornerShape(Radius.button),
        medium = RoundedCornerShape(Radius.control),
        large = RoundedCornerShape(Radius.card),
        extraLarge = RoundedCornerShape(Radius.sheet),
    )
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}

/** The semantic colours used by installed desktop workspace pages. */
fun Palette.workspaceTheme(fontScale: Float): String {
    fun css(color: Color) = "rgba(${(color.red * 255).toInt()},${(color.green * 255).toInt()},${(color.blue * 255).toInt()},${color.alpha})"
    return kotlinx.serialization.json.buildJsonObject {
        put("dark", kotlinx.serialization.json.JsonPrimitive(dark))
        put("font_size", kotlinx.serialization.json.JsonPrimitive(16f * fontScale))
        put("reduce_motion", kotlinx.serialization.json.JsonPrimitive(true))
        put("colors", kotlinx.serialization.json.buildJsonObject {
            val roles = mapOf("--sovra-background" to canvas, "--sovra-surface" to surface,
                "--sovra-foreground" to text, "--sovra-muted-foreground" to secondaryText, "--sovra-muted" to hover, "--sovra-border" to controlBorder,
                "--sovra-primary" to primary, "--sovra-primary-foreground" to primaryForeground, "--sovra-chart-one" to link, "--sovra-chart-two" to warning,
                "--sovra-positive" to success, "--sovra-negative" to danger)
            roles.forEach { (name, color) -> put(name, kotlinx.serialization.json.JsonPrimitive(css(color))) }
        })
    }.toString()
}
