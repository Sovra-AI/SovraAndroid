/* Stands in for the app's one glass surface until `Glass.kt` is merged. Then this file goes. */
package ai.sovra.remote.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape

@Composable
internal fun Modifier.glass(shape: Shape): Modifier = clip(shape).background(LocalPalette.current.surface)
