package ai.sovra.remote.ui

import ai.sovra.remote.data.MapTileCache
import ai.sovra.remote.protocol.ChatPlace
import ai.sovra.remote.protocol.MAP_MAX_ZOOM
import ai.sovra.remote.protocol.MAP_MIN_ZOOM
import ai.sovra.remote.protocol.MAP_TILE_SIZE
import ai.sovra.remote.protocol.MapCamera
import ai.sovra.remote.protocol.OSM_COPYRIGHT_URL
import ai.sovra.remote.protocol.TileCoord
import ai.sovra.remote.protocol.computeMapViewport
import ai.sovra.remote.protocol.geoUri
import ai.sovra.remote.protocol.osmPlaceUrl
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val MAP_VIEWPORT_WIDTH = 640
private const val MAP_VIEWPORT_HEIGHT = 360
private const val PINCH_ZOOM_STEP = 1.35

/**
 * Inverts OSM light tiles and rotates hue 180° so streets, parks, water, and labels
 * read naturally in dark mode while keeping pure white/black from crushing.
 */
private val DARK_OSM_TILE_FILTER: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0.528f, -1.316f, -0.132f, 0f, 248.6f,
            -0.392f, -0.396f, -0.132f, 0f, 248.6f,
            -0.392f, -1.316f, 0.788f, 0f, 248.6f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

private fun isDarkBackground(color: Color): Boolean {
    val luminance = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
    return luminance < 0.5f
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        // No browser or handler installed on this device.
    } catch (_: SecurityException) {
        // Ignore unexpected platform restrictions cleanly.
    }
}

private fun openInMaps(context: Context, place: ChatPlace) {
    val lat = place.latitude ?: return
    val lon = place.longitude ?: return
    val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse(geoUri(lat, lon, place.name)))
    try {
        context.startActivity(geoIntent)
    } catch (_: ActivityNotFoundException) {
        openExternalUrl(context, osmPlaceUrl(lat, lon))
    } catch (_: SecurityException) {
        openExternalUrl(context, osmPlaceUrl(lat, lon))
    }
}

@Composable
fun PlacesMapCard(
    places: List<ChatPlace>,
    canSend: Boolean,
    onAskPlace: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (places.isEmpty()) return
    val p = LocalPalette.current
    val context = LocalContext.current
    val isDark = isDarkBackground(p.canvas)
    val tileCache = remember(context) { MapTileCache.get(context) }

    val firstLocatedIndex = remember(places) { places.indexOfFirst { it.hasCoordinates } }
    var camera by remember(places) { mutableStateOf(MapCamera()) }
    var selectedIndex by remember(places) {
        mutableStateOf(if (firstLocatedIndex >= 0) firstLocatedIndex else null)
    }
    val viewport = remember(places, camera) {
        computeMapViewport(places, MAP_VIEWPORT_WIDTH, MAP_VIEWPORT_HEIGHT, camera)
    }
    val currentCamera by rememberUpdatedState(camera)
    val currentViewport by rememberUpdatedState(viewport)

    val tileBitmaps = remember(places) { mutableStateMapOf<TileCoord, Bitmap>() }
    LaunchedEffect(viewport) {
        val currentViewport = viewport ?: return@LaunchedEffect
        for (tile in currentViewport.tiles) {
            val coord = tile.coord
            if (tileBitmaps.containsKey(coord)) continue
            tileCache.getMemoryCached(coord)?.let {
                tileBitmaps[coord] = it
                continue
            }
            launch {
                val decoded = tileCache.load(coord)
                if (decoded != null) tileBitmaps[coord] = decoded
            }
        }
    }

    Card(modifier.fillMaxWidth()) {
        val locatedCount = places.count { it.hasCoordinates }
        SText(
            if (locatedCount > 0) "Places on the map" else "Places",
            Modifier.semantics { heading() },
            style = Type.label,
        )

        if (viewport != null) {
            val mapShape = RoundedCornerShape(Radius.card)
            val colorFilter = if (isDark) DARK_OSM_TILE_FILTER else null
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(mapShape)
                    .clipToBounds()
                    .background(p.hover)
                    .border(1.dp, p.border, mapShape)
                    .pointerInput(places, MAP_VIEWPORT_WIDTH, MAP_VIEWPORT_HEIGHT) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var pastTouchSlop = false
                            var totalPanX = 0f
                            var totalPanY = 0f
                            var zoomAccum = 1.0
                            var gestureCamera = currentCamera

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 0) break

                                val vp = currentViewport ?: continue
                                if (size.width <= 0 || size.height <= 0) continue

                                val panChange = event.calculatePan()
                                val zoomChange = event.calculateZoom()
                                val isMultiTouch = pressedCount >= 2

                                if (!pastTouchSlop) {
                                    totalPanX += panChange.x
                                    totalPanY += panChange.y
                                    if (isMultiTouch || hypot(totalPanX, totalPanY) > touchSlop) {
                                        pastTouchSlop = true
                                    }
                                }

                                if (pastTouchSlop) {
                                    // Sync in case a button updated camera before this gesture moved.
                                    var nextCamera = gestureCamera
                                    if (panChange != Offset.Zero) {
                                        val effectiveZoom = (vp.baseZoom + nextCamera.zoomDelta)
                                            .coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
                                        val dxVp = panChange.x.toDouble() * vp.widthPx / size.width
                                        val dyVp = panChange.y.toDouble() * vp.heightPx / size.height
                                        nextCamera = nextCamera.panByPixels(dxVp, dyVp, effectiveZoom)
                                    }

                                    if (isMultiTouch && zoomChange.isFinite() && zoomChange > 0f) {
                                        val centroid = event.calculateCentroid(useCurrent = true)
                                        val cxRatio = if (centroid != Offset.Unspecified) {
                                            (centroid.x.toDouble() / size.width).coerceIn(0.0, 1.0)
                                        } else {
                                            0.5
                                        }
                                        val cyRatio = if (centroid != Offset.Unspecified) {
                                            (centroid.y.toDouble() / size.height).coerceIn(0.0, 1.0)
                                        } else {
                                            0.5
                                        }
                                        zoomAccum *= zoomChange.toDouble()
                                        while (zoomAccum >= PINCH_ZOOM_STEP) {
                                            val zoomed = nextCamera.zoomAround(
                                                delta = 1,
                                                baseZoom = vp.baseZoom,
                                                cursorXRatio = cxRatio,
                                                cursorYRatio = cyRatio,
                                                widthPx = vp.widthPx,
                                                heightPx = vp.heightPx,
                                            )
                                            if (zoomed == nextCamera) {
                                                zoomAccum = 1.0
                                                break
                                            }
                                            nextCamera = zoomed
                                            zoomAccum /= PINCH_ZOOM_STEP
                                        }
                                        while (zoomAccum <= 1.0 / PINCH_ZOOM_STEP) {
                                            val zoomed = nextCamera.zoomAround(
                                                delta = -1,
                                                baseZoom = vp.baseZoom,
                                                cursorXRatio = cxRatio,
                                                cursorYRatio = cyRatio,
                                                widthPx = vp.widthPx,
                                                heightPx = vp.heightPx,
                                            )
                                            if (zoomed == nextCamera) {
                                                zoomAccum = 1.0
                                                break
                                            }
                                            nextCamera = zoomed
                                            zoomAccum *= PINCH_ZOOM_STEP
                                        }
                                    } else {
                                        zoomAccum = 1.0
                                    }

                                    if (nextCamera != gestureCamera) {
                                        gestureCamera = nextCamera
                                        camera = nextCamera
                                    }

                                    for (change in event.changes) {
                                        if (change.positionChanged()) {
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        }
                    },
            ) {
                val density = LocalDensity.current
                val boxWidthPx = with(density) { maxWidth.toPx() }
                val boxHeightPx = with(density) { maxHeight.toPx() }
                val pinTouchPx = with(density) { Layout.control.toPx() }
                val gridLineColor = p.border
                val tileScaleX = boxWidthPx / viewport.widthPx
                val tileScaleY = boxHeightPx / viewport.heightPx

                // Subtle cartographic grid fallback plus cached OSM tiles.
                Canvas(Modifier.fillMaxSize()) {
                    val step = size.minDimension / 5f
                    var x = step
                    while (x < size.width) {
                        drawLine(gridLineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        x += step
                    }
                    var y = step
                    while (y < size.height) {
                        drawLine(gridLineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        y += step
                    }
                    for (tile in viewport.tiles) {
                        val bitmap = tileBitmaps[tile.coord] ?: continue
                        val left = (tile.dx * tileScaleX).roundToInt()
                        val top = (tile.dy * tileScaleY).roundToInt()
                        val right = ((tile.dx + MAP_TILE_SIZE) * tileScaleX).roundToInt()
                        val bottom = ((tile.dy + MAP_TILE_SIZE) * tileScaleY).roundToInt()
                        drawImage(
                            image = bitmap.asImageBitmap(),
                            dstOffset = IntOffset(left, top),
                            dstSize = IntSize(
                                (right - left).coerceAtLeast(1),
                                (bottom - top).coerceAtLeast(1),
                            ),
                            colorFilter = colorFilter,
                        )
                    }
                }

                // Numbered pins centered strictly inside the clipped map bounds.
                viewport.pins.filter { it.inView }.forEach { pin ->
                    val place = places.getOrNull(pin.index) ?: return@forEach
                    val isSelected = selectedIndex == pin.index
                    val pinNumber = (pin.index + 1).toString()
                    val offsetX = (pin.xRatio * boxWidthPx - pinTouchPx / 2f).roundToInt()
                    val offsetY = (pin.yRatio * boxHeightPx - pinTouchPx / 2f).roundToInt()
                    Box(
                        Modifier
                            .offset { IntOffset(offsetX, offsetY) }
                            .size(Layout.control)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Select ${place.name}",
                            ) { selectedIndex = pin.index }
                            .semantics {
                                contentDescription = "$pinNumber. ${place.name}"
                                selected = isSelected
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(if (isSelected) 30.dp else 26.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) p.primary else p.surface)
                                .border(
                                    width = if (isSelected) 2.5.dp else 2.dp,
                                    color = if (isSelected) p.primaryForeground else p.primary,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            SText(
                                pinNumber,
                                style = Type.caption.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) p.primaryForeground else p.text,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Top-right zoom controls with 44 dp touch targets.
                Column(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(Space.compact),
                    verticalArrangement = Arrangement.spacedBy(Space.compact),
                    horizontalAlignment = Alignment.End,
                ) {
                    MapControlButton(
                        label = "Zoom in",
                        enabled = viewport.zoom < MAP_MAX_ZOOM,
                        onClick = {
                            camera = camera.zoomAround(
                                delta = 1,
                                baseZoom = viewport.baseZoom,
                                cursorXRatio = 0.5,
                                cursorYRatio = 0.5,
                                widthPx = viewport.widthPx,
                                heightPx = viewport.heightPx,
                            )
                        },
                    ) {
                        SIcon(SovraIcons.Add, null, size = 18.dp, tint = p.text)
                    }
                    MapControlButton(
                        label = "Zoom out",
                        enabled = viewport.zoom > MAP_MIN_ZOOM,
                        onClick = {
                            camera = camera.zoomAround(
                                delta = -1,
                                baseZoom = viewport.baseZoom,
                                cursorXRatio = 0.5,
                                cursorYRatio = 0.5,
                                widthPx = viewport.widthPx,
                                heightPx = viewport.heightPx,
                            )
                        },
                    ) {
                        SIcon(SovraIcons.Minus, null, size = 18.dp, tint = p.text)
                    }
                    if (!camera.isDefault) {
                        Box(
                            Modifier
                                .heightIn(min = Layout.control)
                                .clip(RoundedCornerShape(Radius.button))
                                .background(p.surface.copy(alpha = 0.92f))
                                .border(1.dp, p.controlBorder, RoundedCornerShape(Radius.button))
                                .clickable(role = Role.Button, onClickLabel = "Reset map view") {
                                    camera = MapCamera()
                                }
                                .semantics { contentDescription = "Reset map view" }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            SText("Fit", style = Type.caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                        }
                    }
                }

                // Bottom-right clickable OpenStreetMap attribution pill (44 dp touch target).
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .heightIn(min = Layout.control)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Open OpenStreetMap copyright notice",
                        ) { openExternalUrl(context, OSM_COPYRIGHT_URL) }
                        .semantics { contentDescription = "© OpenStreetMap contributors" }
                        .padding(horizontal = Space.compact, vertical = Space.compact),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(Radius.small))
                            .background(p.surface.copy(alpha = 0.88f))
                            .border(1.dp, p.border, RoundedCornerShape(Radius.small))
                            .padding(horizontal = Space.small, vertical = 2.dp),
                    ) {
                        SText(
                            "© OpenStreetMap contributors",
                            style = Type.caption.copy(textDecoration = TextDecoration.Underline),
                            tone = TextTone.Link,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Selected place banner below the map.
            val selectedPlace = selectedIndex?.let { places.getOrNull(it) }?.takeIf { it.hasCoordinates }
            if (selectedPlace != null) {
                val chosenNumber = (selectedIndex ?: 0) + 1
                SelectedPlaceBanner(
                    number = chosenNumber,
                    place = selectedPlace,
                    onOpenMaps = { openInMaps(context, selectedPlace) },
                )
            }
        }

        // Scannable list of every place (located and unlocated).
        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            places.forEachIndexed { index, place ->
                PlaceRow(
                    number = index + 1,
                    place = place,
                    isSelected = selectedIndex == index && place.hasCoordinates,
                    canSend = canSend,
                    onTapPlace = {
                        if (place.hasCoordinates) {
                            selectedIndex = index
                        } else if (canSend) {
                            onAskPlace(place.name)
                        }
                    },
                    onAsk = { onAskPlace(place.name) },
                    onOpenMaps = { openInMaps(context, place) },
                )
            }
        }
    }
}

@Composable
private fun MapControlButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    Box(
        Modifier
            .size(Layout.control)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(p.surface.copy(alpha = 0.92f))
            .border(1.dp, p.controlBorder, shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun SelectedPlaceBanner(
    number: Int,
    place: ChatPlace,
    onOpenMaps: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.selection)
            .border(1.dp, p.ring.copy(alpha = 0.4f), shape)
            .padding(horizontal = 12.dp, vertical = Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            PlaceBadge(number = number, located = true, emphasized = true)
            Column(Modifier.weight(1f)) {
                SText(place.name, style = Type.label)
                if (place.area.isNotBlank()) {
                    SText(place.area, style = Type.caption, tone = TextTone.Secondary)
                }
            }
        }
        if (place.description.isNotBlank()) {
            SText(place.description, style = Type.caption, tone = TextTone.Secondary)
        }
        SButton(
            "Open in Maps",
            onOpenMaps,
            variant = ButtonVariant.Primary,
            compact = true,
            says = "Open ${place.name} in Maps",
        )
    }
}

@Composable
private fun PlaceRow(
    number: Int,
    place: ChatPlace,
    isSelected: Boolean,
    canSend: Boolean,
    onTapPlace: () -> Unit,
    onAsk: () -> Unit,
    onOpenMaps: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    val rowClickable = place.hasCoordinates || canSend
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isSelected) p.selection else p.hover.copy(alpha = 0.55f))
            .border(1.dp, if (isSelected) p.ring else p.border, shape)
            .padding(horizontal = 12.dp, vertical = Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .clickable(
                    enabled = rowClickable,
                    role = Role.Button,
                    onClickLabel = if (place.hasCoordinates) "Show ${place.name} on map" else "Ask about ${place.name}",
                    onClick = onTapPlace,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            PlaceBadge(number = number, located = place.hasCoordinates, emphasized = isSelected)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(place.name, style = Type.label)
                val meta = buildList {
                    if (place.area.isNotBlank()) add(place.area)
                    if (!place.hasCoordinates) add("No map pin")
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    SText(meta, style = Type.caption, tone = TextTone.Secondary)
                }
                if (place.description.isNotBlank()) {
                    SText(place.description, style = Type.caption, tone = TextTone.Secondary)
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SButton(
                "Ask",
                onAsk,
                variant = ButtonVariant.Ghost,
                compact = true,
                enabled = canSend,
                says = "Ask about ${place.name}",
                whyNot = if (!canSend) "Wait until Sovra is ready to send." else null,
            )
            if (place.hasCoordinates) {
                SButton(
                    "Open in Maps",
                    onOpenMaps,
                    variant = ButtonVariant.Secondary,
                    compact = true,
                    says = "Open ${place.name} in Maps",
                )
            }
        }
    }
}

@Composable
private fun PlaceBadge(number: Int, located: Boolean, emphasized: Boolean) {
    val p = LocalPalette.current
    val background = when {
        !located -> p.surface
        emphasized -> p.primary
        else -> p.selection
    }
    val borderColor = when {
        !located -> p.controlBorder
        emphasized -> p.primaryForeground
        else -> p.primary
    }
    val textColor = when {
        !located -> p.mutedText
        emphasized -> p.primaryForeground
        else -> p.text
    }
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(background)
            .border(1.5.dp, borderColor, CircleShape)
            .semantics {
                contentDescription = if (located) "Pin $number" else "No map pin"
            },
        contentAlignment = Alignment.Center,
    ) {
        SText(
            if (located) number.toString() else "–",
            style = Type.caption.copy(fontWeight = FontWeight.Bold, color = textColor),
            maxLines = 1,
        )
    }
}
