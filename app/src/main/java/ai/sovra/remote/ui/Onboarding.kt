/*
 * The first-run tour: five short pages on what the app does, how pairing works, how to
 * ask Sovra for things, how to watch coding agents and why it is private. Swipe or tap Next; Skip ends it any time.
 * Shown once, and again from Settings.
 */
package ai.sovra.remote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** @param icon null for the bird itself. */
private data class TourPage(val icon: ImageVector?, val title: String, val body: String)

private val TOUR = listOf(
    TourPage(
        null, "Sovra, in your pocket",
        "Ask Sovra for anything from your phone. Your computer does the work, and the answer shows up here.",
    ),
    TourPage(
        SovraIcons.Scan, "Connect your computers",
        "In Sovra’s Settings on your computer, give it a name and choose “Save name”. " +
            "Choose “Use Sovra from your phone” to get a code to scan. " +
            "On your phone, tap the bird to add another computer or switch between them.",
    ),
    TourPage(
        SovraIcons.Skills, "Just ask",
        "Type a message and send it. Tap + to add a photo or use a skill, like searching the web or making a table. Your chats and the rest of Sovra are in the tabs.",
    ),
    TourPage(
        SovraIcons.Sessions, "Watch your coding sessions",
        "Tap the bird, then Sessions, to see what’s happening on your computer. A number on the bird means something is new or needs you. You can answer questions, approve steps, send a message or start a new session.",
    ),
    TourPage(
        SovraIcons.Lock, "Private by design",
        "Everything is encrypted between your phone and your computer. It works on Wi-Fi or mobile data while your computer is awake and Sovra is running.",
    ),
)

/** The page's picture on a circle. */
@Composable
private fun TourPicture(icon: ImageVector?, size: Dp) {
    val p = LocalPalette.current
    Box(Modifier.size(size).clip(CircleShape).background(p.surface), contentAlignment = Alignment.Center) {
        if (icon == null) Bird(size * 0.62f) else SIcon(icon, null, tint = p.link, size = size * 0.42f)
    }
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val p = LocalPalette.current
    val pager = rememberPagerState { TOUR.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == TOUR.lastIndex

    Column(Modifier.fillMaxSize().background(p.canvas).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!last) SButton("Skip", onDone, variant = ButtonVariant.Ghost, compact = true, hint = "Skip the tour")
            else Box(Modifier.height(Layout.control))
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
            val page = TOUR[index]
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val fontScale = LocalDensity.current.fontScale
                val landscapeCompact = maxWidth >= 560.dp && maxHeight < 420.dp * fontScale
                val showIllustration = maxHeight >= 220.dp * fontScale
                if (landscapeCompact) {
                    Readable(Modifier.fillMaxSize(), maxWidth = 840.dp) {
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = Space.extra, vertical = Space.medium),
                            horizontalArrangement = Arrangement.spacedBy(Space.extra),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (showIllustration) {
                                TourPicture(page.icon, 116.dp)
                            }
                            Column(
                                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(Space.medium),
                            ) {
                                SText(page.title, Modifier.semantics { heading() }, style = Type.pageTitle)
                                SText(page.body, style = Type.body, tone = TextTone.Secondary)
                            }
                        }
                    }
                } else {
                    val roomy = maxHeight >= 360.dp * fontScale
                    Readable(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.large, vertical = if (roomy) Space.large else Space.medium),
                            verticalArrangement = Arrangement.spacedBy(
                                if (roomy) Space.large else Space.medium,
                                if (roomy) Alignment.CenterVertically else Alignment.Top,
                            ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (roomy) {
                                TourPicture(page.icon, 136.dp)
                            }
                            SText(page.title, Modifier.semantics { heading() }, style = Type.pageTitle.copy(textAlign = TextAlign.Center))
                            SText(page.body, style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary)
                        }
                    }
                }
            }
        }
        Readable {
            Column(
                Modifier.padding(horizontal = Space.large, vertical = Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.medium),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    modifier = Modifier.semantics { contentDescription = "Page ${pager.currentPage + 1} of ${TOUR.size}" },
                ) {
                    TOUR.indices.forEach { index ->
                        val current = index == pager.currentPage
                        Box(
                            Modifier
                                .height(8.dp)
                                .width(if (current) 26.dp else 8.dp)
                                .clip(CircleShape)
                                .background(if (current) p.primary else p.surfaceContainerHighest),
                        )
                    }
                }
                SButton(
                    if (last) "Get started" else "Next",
                    { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Primary,
                )
            }
        }
    }
}
