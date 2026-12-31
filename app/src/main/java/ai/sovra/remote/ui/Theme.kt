/*
 * Sovra design tokens, ported from the Sovra Harness design system
 * (`crates/sovra-ui/src/design/palette.rs` and `tokens.rs`) by way of the Expo app's
 * `src/theme/tokens.ts`. Raw colours live only here, named by what they are for. Mobile
 * adaptations: 48 dp minimum touch targets, tonal surfaces and a clear type hierarchy.
 *
 * Surfaces are told apart by tone, never by an outline: canvas, then surface, then raised.
 * Things that belong together stand close; there are no lines between them.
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
    val lilac = Color(0xFFC9A8F7)
    /** Slightly deeper than brand indigo so white labels pass 4.5:1. */
    val indigoFill = Color(0xFF5566E6)
    /** The dark theme's canvas, which the dark tiles are mixed over. */
    val night = Color(0xFF131118)
    /** The bird, light where the light falls on it. The same three on both themes, as in the logo file. */
    val bird = listOf(Color(0xFFA855F7), Color(0xFF9333EA), Color(0xFF7E22CE))
}

/** The colours of a small coloured tile (a kind of file, an icon in a list): its ground and what is drawn on it. */
@Immutable
data class TileTone(val fill: Color, val ink: Color)

/** A page in a frame: its ground, its words, and its signs and quieter words. */
@Immutable
data class PageTone(val ground: Color, val ink: Color, val quiet: Color)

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
    /** The page itself. */
    val canvas: Color,
    /** What stands on the page: cards, the message box, round buttons, sheets. */
    val surface: Color,
    /** Raised or pressed, on a surface: a button in a card, the person's own message. */
    val hover: Color,
    val text: Color,
    val secondaryText: Color,
    val mutedText: Color,
    val link: Color,
    /** A tonal edge for what has no ground of its own (a map's grid, the depth lines of a list). */
    val border: Color,
    /** The edge of a box to type in and of an empty tick box: 3:1 on whatever they stand on. */
    val controlBorder: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
    val ring: Color,
    val primary: Color,
    val primaryForeground: Color,
    val selection: Color,
    val composerBackground: Color,
    val sendReadyBackground: Color,
    val sendReadyForeground: Color,
    val stopBackground: Color,
    val userBubble: Color,
    val codeBackground: Color,
    /** What Sovra itself says in the empty chat, and the words on it. Used for nothing else. */
    val speech: Color,
    val speechText: Color,
    /** Behind the tabs at the side of a wide window. */
    val side: Color,
    val surfaceContainerLowest: Color = surface,
    val surfaceContainerLow: Color = surface,
    val surfaceContainerHigh: Color = hover,
    val surfaceContainerHighest: Color = hover,
    /**
     * The line the older look drew round and between things. The look now tells them apart by
     * tone and space, so it is clear. Only the project pages still ask for it; it can go with
     * their redesign. What needs an edge to be seen uses [border] or [controlBorder].
     */
    val hairline: Color = Color.Transparent,
) {
    /**
     * A button that is not the main one, or a choice that is not taken. A veil of the text's
     * colour, as on the desktop, and not a tone of its own: buttons stand on the page, in cards,
     * in sheets and on tinted notices, and must differ from each. Not for anything over a picture.
     */
    val buttonGround: Color get() = text.copy(alpha = if (dark) 0.10f else 0.07f)

    /**
     * The ground of what waits for the person's OK, and of a warning: a warm amber. A tone of its
     * own and not a veil of [warning], which is so dark in the light theme that it gave a dusty
     * pink. Opaque, so it may stand over a page. All coloured words read on it (`ThemeTest`).
     */
    val warningGround: Color get() = if (dark) Color(0xFF36260F) else Color(0xFFFDEED2)

    /**
     * The tint of [glass] over the blurred page. Over the bare page it gives [surface]. It is as
     * see-through as the words on it allow over a white or a black photo (`GlassTest`).
     */
    val glass: Color get() = if (dark) Color(0xBD221F2E) else Color(0xBDECE8F7)
    /** The light on the rim of glass, at its top and at its bottom. Only a sheen: nothing depends on seeing it. */
    val glassRim: Pair<Color, Color> get() = Color.White.copy(alpha = if (dark) 0.16f else 0.70f) to Color.White.copy(alpha = if (dark) 0.04f else 0.20f)
    /** Words on glass that are not the first to read: a hint in the message box, a tab that is not chosen. */
    val glassQuiet: Color get() = if (dark) Color(0xFFD9D5E6) else Color(0xFF3D384B)
    /** The one coloured thing on glass: what to press there, and the sign of the chosen tab. */
    val glassLink: Color get() = if (dark) Color(0xFFE0CEFF) else Color(0xFF4C1D95)
    /** Behind the bird on its glass, gone at the rim: over a photo its violet would be lost without it. */
    val birdHalo: Brush get() = Brush.radialGradient(0f to surface.copy(alpha = 0.9f), 0.7f to surface.copy(alpha = 0.8f), 1f to surface.copy(alpha = 0f))

    /** 102° violet → indigo, the desktop's `button_primary`. */
    val primaryGradient: Brush = Brush.horizontalGradient(listOf(Brand.violet, Brand.indigoFill))

    /** Tones for small coloured tiles: violet, sky, green, amber, pink, teal, neutral. */
    val tiles: List<TileTone> = tileTones(dark)

    /** The lines of a change, the desktop's `DiffTokens`. */
    val addedText: Color get() = if (dark) Color(0xFF86EFAC) else Color(0xFF166534)
    val removedText: Color get() = if (dark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
    val addedBackground: Color get() = success.copy(alpha = if (dark) 0.16f else 0.12f)
    val removedBackground: Color get() = danger.copy(alpha = if (dark) 0.14f else 0.10f)

    /** Coral, for a diagram beside the other things to make. Not one of [tiles], whose order is shared. */
    val coral: TileTone get() =
        if (dark) TileTone(mixed(Color(0xFFEF4444), 0.20f, Brand.night), Color(0xFFFCA5A5))
        else TileTone(mixed(Color(0xFFEF4444), 0.13f, Color.White), Color(0xFF991B1B))

    /** The first page of something written, in its frame: paper is light in both themes, and dimmed in the dark one. */
    val paper: PageTone get() = PageTone(if (dark) Color(0xFFDEDEDF) else Color.White, Color(0xFF211D2E), Color(0xFF5B566B))
    /** The page of code or data, and of what has no words to show. Dark in both themes. */
    val darkPage: PageTone get() = PageTone(Color(0xFF0E0C13), Color(0xFFF1EFF7), Color(0xFFBBB7CB))

    /** The bird's own colours, lightest first. */
    val bird: List<Color> get() = Brand.bird

    /** The camera screen is always dark, whatever the appearance. */
    val scannerBackground: Color get() = Color.Black
    val scannerText: Color get() = Color.White

    /** Six board accent tones matching the desktop's `BOARD_COLOR_COUNT = 6`. */
    val boardTones: List<Color> get() = if (dark) listOf(
        Color(0xFF9F67FF), // Violet
        Color(0xFF38BDF8), // Sky
        Color(0xFF34D399), // Emerald
        Color(0xFFFBBF24), // Amber
        Color(0xFFFB7185), // Rose
        Color(0xFF818CF8), // Indigo
    ) else listOf(
        Color(0xFF7C3AED), // Violet
        Color(0xFF0284C7), // Sky
        Color(0xFF059669), // Emerald
        Color(0xFFD97706), // Amber
        Color(0xFFE11D48), // Rose
        Color(0xFF4F46E5), // Indigo
    )

    fun boardTone(colorIndex: Int): Color {
        val tones = boardTones
        return tones[((colorIndex % tones.size) + tones.size) % tones.size]
    }
}

val DarkPalette = Palette(
    dark = true,
    canvas = Brand.night, surface = Color(0xFF1E1B28), hover = Color(0xFF2A2638),
    text = Color(0xFFF1EFF7), secondaryText = Color(0xFFBBB7CB), mutedText = Color(0xFFA9A5BA), link = Brand.lilac,
    border = Color(0xFF2A2638), controlBorder = Color(0xFF827D95),
    danger = Color(0xFFF26666), success = Color(0xFF22C55E), warning = Color(0xFFF59E0B),
    ring = Brand.violetLight, primary = Brand.violet, primaryForeground = Color.White,
    selection = Brand.violet.copy(alpha = 0.24f),
    composerBackground = Color(0xFF1E1B28),
    sendReadyBackground = Color(0xFFF1EFF7), sendReadyForeground = Brand.night, stopBackground = Color(0xFFDC2626),
    userBubble = Color(0xFF2A2638), codeBackground = Color(0xFF0E0C13),
    speech = Color(0xFF34215E), speechText = Color(0xFFF5EFFF),
    side = Color(0xFF0E0C13),
    surfaceContainerLowest = Color(0xFF0E0C13),
    surfaceContainerLow = Color(0xFF1E1B28),
    surfaceContainerHigh = Color(0xFF2A2638),
    surfaceContainerHighest = Color(0xFF383349),
)

val LightPalette = Palette(
    dark = false,
    canvas = Color(0xFFFBFAFE), surface = Color(0xFFF0EDF9), hover = Color(0xFFE6E1F4),
    text = Color(0xFF211D2E), secondaryText = Color(0xFF5B566B), mutedText = Color(0xFF625D73), link = Brand.violetDeep,
    border = Color(0xFFE6E1F4), controlBorder = Color(0xFF7D7891),
    danger = Color(0xFFB91C1C), success = Color(0xFF146C33), warning = Color(0xFF9A4308),
    ring = Brand.violetDeep, primary = Brand.violet, primaryForeground = Color.White,
    selection = Brand.violet.copy(alpha = 0.10f),
    composerBackground = Color(0xFFF0EDF9),
    sendReadyBackground = Color(0xFF211D2E), sendReadyForeground = Color(0xFFFBFAFE), stopBackground = Color(0xFFDC2626),
    userBubble = Color(0xFFE6E1F4), codeBackground = Color(0xFFF3F0FB),
    speech = Color(0xFFE4D7FD), speechText = Color(0xFF26134D),
    side = Color(0xFFF3F0FB),
    surfaceContainerLowest = Color(0xFFF3F0FB),
    surfaceContainerLow = Color(0xFFF0EDF9),
    surfaceContainerHigh = Color(0xFFE6E1F4),
    surfaceContainerHighest = Color(0xFFD9D2EC),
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

/** Round shapes. Buttons and one-line boxes are full pills ([field]), icon buttons are circles. */
object Radius {
    val small = 8.dp
    val button = 14.dp
    val control = 18.dp
    /** A button, a search box, a notice: a full pill at 48 dp, still round when its words wrap. */
    val field = 24.dp
    val panel = 24.dp
    val card = 24.dp
    val sheet = 28.dp
    /** What Sovra says, and the message box. */
    val bubble = 28.dp
    /** The one small corner of a bubble, at whoever is speaking. */
    val tail = 8.dp
    val pill = 999.dp
}

object Layout {
    /** Android accessibility minimum touch target. */
    val control = 48.dp
    /** Android's own minimum, kept as an alias for screens that name it explicitly. */
    val touch = 48.dp
    val compactControl = 36.dp
    /** Between glass and what rests beside it on the page. The words that go under the glass are soft over this distance. */
    val glassGap = 16.dp
    /** Widest a column of text and controls grows on tablets, foldables and landscape. */
    val readable = 640.dp
    val navigationRail = 88.dp
    /** A short window's rail, where the bird and New chat stand side by side so that every tab still fits. */
    val shortNavigationRail = 96.dp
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
    /** What Sovra says in the empty chat, and the same in the two smaller sizes for less room. */
    val speech = TextStyle(fontSize = 27.sp, lineHeight = 33.5.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.27).sp)
    val speechMedium = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.2).sp)
    val speechSmall = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.1).sp)
    /** No larger than the page's own words: for large text on a small phone. */
    val speechLeast = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    val greeting = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium)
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
        onSecondary = palette.canvas,
        secondaryContainer = palette.surfaceContainerHigh,
        onSecondaryContainer = palette.text,
        tertiary = palette.warning,
        onTertiary = palette.canvas,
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
        onError = palette.canvas,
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
    CompositionLocalProvider(LocalPalette provides palette, LocalGlassPages provides rememberGlassPages()) {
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
