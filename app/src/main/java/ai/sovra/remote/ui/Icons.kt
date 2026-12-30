/*
 * The app's few icons, drawn on a 24 dp grid as 2 dp rounded strokes so they match at any
 * size and tint from the palette. No icon library: the set is small and fixed.
 */
package ai.sovra.remote.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private fun icon(name: String, stroke: String, fill: String? = null): ImageVector {
    val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    if (fill != null) builder.addPath(addPathNodes(fill), fill = SolidColor(Color.Black))
    builder.addPath(
        addPathNodes(stroke),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
    return builder.build()
}

object SovraIcons {
    val Chat = icon("Chat", "M7 5h10a3 3 0 0 1 3 3v6a3 3 0 0 1-3 3h-5l-4.5 3.5V17H7a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3z")
    val Code = icon("Code", "M9 8l-4 4 4 4M15 8l4 4-4 4M13 6l-2 12")
    val Folder = icon("Folder", "M4 7a1 1 0 0 1 1-1h4l2 2h8a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z")
    val Play = icon("Play", "M8 5.5v13l10-6.5z")
    val Undo = icon("Undo", "M9 7L5 11l4 4M5 11h9a5 5 0 0 1 0 10h-3")
    val Alert = icon("Alert", "M12 4l9 16H3zM12 10v4M12 17h.01")
    val Chats = icon("Chats", "M9 6h11M9 12h11M9 18h11M4.5 6h.01M4.5 12h.01M4.5 18h.01")
    val Skills = icon("Skills", "M11 4l1.8 6.2L19 12l-6.2 1.8L11 20l-1.8-6.2L3 12l6.2-1.8zM19 3v4M17 5h4")
    val More = icon("More", "M6 5h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM15 5h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM6 14h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1zM15 14h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z")
    val Settings = icon("Settings", "M4 7h9M19 7h1M4 17h3M13 17h7M16 5a2 2 0 1 1 0 4a2 2 0 1 1 0-4zM10 15a2 2 0 1 1 0 4a2 2 0 1 1 0-4z")
    val Send = icon("Send", "M12 19V5M6 11l6-6 6 6")
    val Stop = icon("Stop", "M8 7h8a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1z", fill = "M8 7h8a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1z")
    val Mic = icon("Microphone", "M9 5a3 3 0 0 1 6 0v6a3 3 0 0 1-6 0zM5 11a7 7 0 0 0 14 0M12 18v4M9 22h6")
    val Add = icon("Add", "M12 5v14M5 12h14")
    val Compose = icon("Compose", "M12 5H7a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-5M15.5 4.5a2.1 2.1 0 0 1 3 3L12 14l-4 1 1-4z")
    val Search = icon("Search", "M11 4a7 7 0 1 1 0 14a7 7 0 1 1 0-14zM20 20l-4-4")
    val Up = icon("Up", "M12 19V5M6 11l6-6 6 6")
    val Back = icon("Back", "M15 5l-7 7 7 7")
    val Close = icon("Close", "M6 6l12 12M18 6L6 18")
    val Chevron = icon("Chevron", "M9 5l7 7-7 7")
    val Computer = icon("Computer", "M5 4h14a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1zM9 20h6M12 16v4")
    val Phone = icon("Phone", "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM11 18h2")
    val Scan = icon("Scan", "M4 9V5a1 1 0 0 1 1-1h4M15 4h4a1 1 0 0 1 1 1v4M20 15v4a1 1 0 0 1-1 1h-4M9 20H5a1 1 0 0 1-1-1v-4M8 12h8")
    val Lock = icon("Lock", "M7 11h10a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-7a1 1 0 0 1 1-1zM8 11V8a4 4 0 0 1 8 0v3")
    val Signal = icon("Signal", "M12 12h.01M8.5 15.5a5 5 0 0 1 0-7M15.5 8.5a5 5 0 0 1 0 7M5.6 18.4a9 9 0 0 1 0-12.8M18.4 5.6a9 9 0 0 1 0 12.8")
    val WifiOff = icon("WifiOff", "M4 9a12 12 0 0 1 16 0M7 12.5a7.5 7.5 0 0 1 10 0M10 16a3 3 0 0 1 4 0M12 19.5h.01M4 4l16 16")
    val PhoneOff = icon("PhoneOff", "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM11 18h2M4 4l16 16")
    val Hourglass = icon("Hourglass", "M7 4h10M7 20h10M8 4v3a4 4 0 0 0 1.6 3.2L12 12l2.4-1.8A4 4 0 0 0 16 7V4M8 20v-3a4 4 0 0 1 1.6-3.2L12 12l2.4 1.8A4 4 0 0 1 16 17v3")
    val Refresh = icon("Refresh", "M20 12a8 8 0 1 1-2.3-5.6M20 4v4h-4")
    /** Two arrows that turn: something else in the place of this. */
    val Turn = icon("Turn", "M4 12a8 8 0 0 1 14-5.3L20 9M20 4v5h-5M20 12a8 8 0 0 1-14 5.3L4 15M4 20v-5h5")
    val Mail = icon("Mail", "M5 6h14a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1zM4.5 7.5L12 13l7.5-5.5")
    val Keyboard = icon("Keyboard", "M4 6h16a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1zM7 10h.01M11 10h.01M15 10h.01M8 14h8")
    val Bell = icon("Bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4")
    val Check = icon("Check", "M5 12l5 5 9-10")
    val Sessions = icon("Sessions", "M7 4h10M5 7h14M5 10h14a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2z")
    val Team = icon("Team", "M9 11a3 3 0 1 0 0-6a3 3 0 1 0 0 6zM3 20v-1a5 5 0 0 1 5-5h2a5 5 0 0 1 5 5v1M16 5.5a3 3 0 0 1 0 5.5M18 14a5 5 0 0 1 3 4.6V20")
    val Calendar = icon("Calendar", "M5 5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM4 10h16M8 3v4M16 3v4")
    val Chip = icon("Chip", "M8 7h8a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1zM10 3v4M14 3v4M10 17v4M14 17v4M3 10h4M3 14h4M17 10h4M17 14h4")
    val Book = icon("Book", "M4 5h6a2 2 0 0 1 2 2v13a2 2 0 0 0-2-2H4zM20 5h-6a2 2 0 0 0-2 2v13a2 2 0 0 1 2-2h6z")
    val Person = icon("Person", "M12 11a4 4 0 1 0 0-8a4 4 0 1 0 0 8zM4 21v-1a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v1")
    val Stack = icon("Stack", "M12 4c4.4 0 8 1.3 8 3s-3.6 3-8 3-8-1.3-8-3 3.6-3 8-3zM4 7v10c0 1.7 3.6 3 8 3s8-1.3 8-3V7M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3")
    val Link = icon("Link", "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1")
    val Plugins = icon("Plugins", "M10 4a2 2 0 1 1 4 0v2h3a1 1 0 0 1 1 1v3h2a2 2 0 1 1 0 4h-2v3a1 1 0 0 1-1 1h-3v-2a2 2 0 1 0-4 0v2H7a1 1 0 0 1-1-1v-3H4a2 2 0 1 1 0-4h2V7a1 1 0 0 1 1-1h3z")
    val Heart = icon("Heart", "M12 20s-7-4.6-7-10a4 4 0 0 1 7-2.5A4 4 0 0 1 19 10c0 5.4-7 10-7 10z")
    val Workflow = icon("Workflow", "M5 4h5v5H5zM14 15h5v5h-5zM7.5 9v5a3 3 0 0 0 3 3H14")
    val Question = icon("Question", "M12 3.5a8.5 8.5 0 1 1 0 17a8.5 8.5 0 1 1 0-17zM9.5 9.5a2.5 2.5 0 1 1 3.6 2.2c-.7.4-1.1.9-1.1 1.8M12 16.5h.01")
    val Eye = icon("Eye", "M3 12c2.4-4 5.4-6 9-6s6.6 2 9 6c-2.4 4-5.4 6-9 6s-6.6-2-9-6zM12 9.5a2.5 2.5 0 1 1 0 5a2.5 2.5 0 1 1 0-5z")
    val Leaves = icon("Leaves", "M14 5h5v5M19 5l-8 8M11 5H6a1 1 0 0 0-1 1v12a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-5")
    val Minus = icon("Minus", "M5 12h14")
    val ThumbDown = icon("ThumbDown", "M17 4v10M17 4h2.5a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H17l-4 6.5a1 1 0 0 1-.9.5A2.1 2.1 0 0 1 10 18.9l.8-4.4H5.4a2 2 0 0 1-1.9-2.6l2-6.5A2 2 0 0 1 7.4 4z")
    val NoReply = icon("NoReply", "M7 5h10a3 3 0 0 1 3 3v6a3 3 0 0 1-3 3h-5l-4.5 3.5V17H7a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3zM4 4l16 16")
    val Ahead = icon("Ahead", "M20.3 10.2A8.5 8.5 0 0 1 20.3 13.8M19.1 16.6A8.5 8.5 0 0 1 16.6 19.1M13.8 20.3A8.5 8.5 0 0 1 10.2 20.3M7.4 19.1A8.5 8.5 0 0 1 4.9 16.6M3.7 13.8A8.5 8.5 0 0 1 3.7 10.2M4.9 7.4A8.5 8.5 0 0 1 7.4 4.9M10.2 3.7A8.5 8.5 0 0 1 13.8 3.7M16.6 4.9A8.5 8.5 0 0 1 19.1 7.4")
    val Document = icon("Document", "M7 3h7l5 5v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM14 3v5h5M9 13h6M9 17h6")
    val Pause = icon("Pause", "M8 6h2.5v12H8zM13.5 6H16v12h-2.5z", fill = "M8 6h2.5v12H8zM13.5 6H16v12h-2.5z")
    val Expand = icon("Expand", "M15 4h5v5M20 4l-6 6M9 20H4v-5M4 20l6-6")
    val Copy = icon("Copy", "M9 9h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1")
    val Share = icon("Share", "M12 3v12M7 8l5-5 5 5M5 15v4a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-4")
    val Download = icon("Download", "M12 4v11M7 10l5 5 5-5M5 19h14")
    val Volume = icon("Volume", "M5 9v6h4l5 4V5l-5 4H5zM17.5 9.5a3.5 3.5 0 0 1 0 5M19.8 7.2a7 7 0 0 1 0 9.6")
    val Rewind15 = icon("Rewind15", "M12 5a7 7 0 1 1-6.5 4.4M12 5L9 2.5M12 5L9 7.5M10 12.5l1.5-1v4M14 11.5h2v2h-2v2h2")
    val Forward15 = icon("Forward15", "M12 5a7 7 0 1 0 6.5 4.4M12 5l3-2.5M12 5l3 2.5M8.5 12.5l1.5-1v4M12.5 11.5h2v2h-2v2h2")
    val Video = icon("Video", "M4 7a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7zM17 10l4-2.5v9L17 14")
    val Pdf = icon("Pdf", "M7 3h7l5 5v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM14 3v5h5M8 16v-4h1.5a1.2 1.2 0 0 1 0 2.4H8M13.5 12h1.2a1.8 1.8 0 0 1 0 3.6h-1.2V12z")
    val Table = icon("Table", "M4 6a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6zM4 10h16M4 15h16M10 10v10M15 10v10")
}

@Composable
fun SIcon(icon: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = LocalPalette.current.text) {
    androidx.compose.material3.Icon(icon, contentDescription, modifier.size(size), tint = tint)
}
