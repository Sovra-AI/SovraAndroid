/* The three icons only Code needs, on the same grid and with the same strokes as `Icons.kt`. */
package ai.sovra.remote.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

internal object CodeIcons {
    val Branch = icon("Branch", "M7 3.6a2.4 2.4 0 1 1 0 4.8a2.4 2.4 0 1 1 0-4.8zM7 15.6a2.4 2.4 0 1 1 0 4.8a2.4 2.4 0 1 1 0-4.8zM17 6.6a2.4 2.4 0 1 1 0 4.8a2.4 2.4 0 1 1 0-4.8zM7 8.4v7.2M17 11.4c0 3-4 3.6-7.6 4.6")
    val Terminal = icon("Terminal", "M4 6l6 6-6 6M12 18h8")
    val Dots = icon("Dots", "M6 12h.01M12 12h.01M18 12h.01")
}

private fun icon(name: String, strokes: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
    addPathNodes(strokes),
    stroke = SolidColor(Color.Black),
    strokeLineWidth = 2f,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
).build()
