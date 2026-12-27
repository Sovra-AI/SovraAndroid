package ai.sovra.remote.protocol

import java.net.URLEncoder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

const val MAP_TILE_SIZE = 256
const val MAP_MIN_ZOOM = 1
const val MAP_MAX_ZOOM = 18
const val MAP_DEFAULT_SINGLE_ZOOM = 15
const val MAP_MAX_TILES = 25
const val OSM_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"

private const val MAX_MERCATOR_LAT = 85.05112878
private const val HORIZONTAL_PADDING_RATIO = 0.18
private const val VERTICAL_PADDING_RATIO = 0.22
private const val OVERLAP_DISTANCE_PX = 24.0

data class TileCoord(val z: Int, val x: Int, val y: Int)

data class ViewportTile(val coord: TileCoord, val dx: Int, val dy: Int)

data class ProjectedPin(val index: Int, val xRatio: Float, val yRatio: Float, val inView: Boolean)

data class MapCamera(
    val zoomDelta: Int = 0,
    val panX: Double = 0.0,
    val panY: Double = 0.0,
) {
    val isDefault: Boolean
        get() = zoomDelta == 0 && abs(panX) <= 1e-12 && abs(panY) <= 1e-12

    fun panByPixels(dxPx: Double, dyPx: Double, zoom: Int): MapCamera {
        val worldPx = (1 shl zoom.coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)).toDouble() * MAP_TILE_SIZE
        val nextPanX = ((panX - dxPx / worldPx + 0.5).mod(1.0)) - 0.5
        val nextPanY = (panY - dyPx / worldPx).coerceIn(-1.0, 1.0)
        return copy(panX = nextPanX, panY = nextPanY)
    }

    fun zoomAround(
        delta: Int,
        baseZoom: Int,
        cursorXRatio: Double,
        cursorYRatio: Double,
        widthPx: Int,
        heightPx: Int,
    ): MapCamera {
        val oldZoom = (baseZoom + zoomDelta).coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
        val newZoom = (oldZoom + delta).coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
        if (newZoom == oldZoom) return this
        val oldWorldPx = worldSize(oldZoom)
        val newWorldPx = worldSize(newZoom)
        val offsetX = (cursorXRatio.coerceIn(0.0, 1.0) - 0.5) * widthPx
        val offsetY = (cursorYRatio.coerceIn(0.0, 1.0) - 0.5) * heightPx
        val scaleDiff = 1.0 / oldWorldPx - 1.0 / newWorldPx
        return MapCamera(
            zoomDelta = newZoom - baseZoom,
            panX = ((panX + offsetX * scaleDiff + 0.5).mod(1.0)) - 0.5,
            panY = (panY + offsetY * scaleDiff).coerceIn(-1.0, 1.0),
        )
    }
}

data class MapViewport(
    val centerLat: Double,
    val centerLon: Double,
    val zoom: Int,
    val baseZoom: Int,
    val widthPx: Int,
    val heightPx: Int,
    val tiles: List<ViewportTile>,
    val pins: List<ProjectedPin>,
)

fun osmTileUrl(coord: TileCoord): String =
    "https://tile.openstreetmap.org/${coord.z}/${coord.x}/${coord.y}.png"

fun geoUri(lat: Double, lon: Double, label: String): String {
    val encodedLabel = URLEncoder.encode(label, "UTF-8").replace("+", "%20")
    return "geo:$lat,$lon?q=$lat,$lon($encodedLabel)"
}

fun osmPlaceUrl(lat: Double, lon: Double, zoom: Int = 16): String {
    val safeZoom = zoom.coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
    val latText = String.format(Locale.US, "%.6f", lat)
    val lonText = String.format(Locale.US, "%.6f", lon)
    return "https://www.openstreetmap.org/?mlat=$latText&mlon=$lonText#map=$safeZoom/$latText/$lonText"
}

/**
 * Computes a Web Mercator slippy-map viewport covering the located items in [places].
 * Returns `null` when there are no places with valid coordinates or dimensions are non-positive.
 * [ProjectedPin.index] always refers to the original index in [places].
 */
fun computeMapViewport(
    places: List<ChatPlace>,
    widthPx: Int,
    heightPx: Int,
    zoomDelta: Int = 0,
): MapViewport? = computeMapViewport(places, widthPx, heightPx, MapCamera(zoomDelta = zoomDelta))

/**
 * Computes a Web Mercator slippy-map viewport covering the located items in [places]
 * with the interactive [camera] offset applied.
 * Returns `null` when there are no places with valid coordinates or dimensions are non-positive.
 * [ProjectedPin.index] always refers to the original index in [places].
 */
fun computeMapViewport(
    places: List<ChatPlace>,
    widthPx: Int,
    heightPx: Int,
    camera: MapCamera,
): MapViewport? {
    if (widthPx <= 0 || heightPx <= 0) return null
    val located = places.mapIndexedNotNull { index, place ->
        val lat = place.latitude
        val lon = place.longitude
        if (lat != null && lon != null) Triple(index, lat, lon) else null
    }
    if (located.isEmpty()) return null

    val (baseCenterLat, baseCenterLon, baseZoom) = if (located.size == 1) {
        val (_, lat, lon) = located.first()
        Triple(lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT), normalizeLon(lon), MAP_DEFAULT_SINGLE_ZOOM)
    } else {
        val (minLon, maxLon) = shortestLonSpan(located.map { normalizeLon(it.third) })
        val minLat = located.minOf { it.second.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT) }
        val maxLat = located.maxOf { it.second.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT) }
        val cLon = normalizeLon((minLon + maxLon) / 2.0)

        // Compute latitude center in Mercator Y space so pins sit balanced vertically.
        val yTopRef = latToWorldY(maxLat, 0)
        val yBottomRef = latToWorldY(minLat, 0)
        val cLat = worldYToLat((yTopRef + yBottomRef) / 2.0, 0)

        val lonSpan = maxLon - minLon
        val latSpanMercator = yBottomRef - yTopRef
        val zoom = if (lonSpan < 1e-6 && latSpanMercator < 1e-6) {
            MAP_DEFAULT_SINGLE_ZOOM
        } else {
            val usableW = (widthPx * (1.0 - HORIZONTAL_PADDING_RATIO)).coerceAtLeast(1.0)
            val usableH = (heightPx * (1.0 - VERTICAL_PADDING_RATIO)).coerceAtLeast(1.0)
            (MAP_MAX_ZOOM downTo MAP_MIN_ZOOM).firstOrNull { z ->
                val world = worldSize(z)
                val spanW = (lonSpan / 360.0) * world
                val spanH = latSpanMercator * (1L shl z)
                spanW <= usableW && spanH <= usableH
            } ?: MAP_MIN_ZOOM
        }
        Triple(cLat, cLon, zoom)
    }

    val zoom = (baseZoom + camera.zoomDelta).coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
    val world = worldSize(zoom)
    val halfWorld = world / 2.0
    val baseCenterX = (baseCenterLon + 180.0) / 360.0
    val baseCenterY = latToWorldY(baseCenterLat, 0) / MAP_TILE_SIZE
    val halfHNorm = (heightPx / (2.0 * world)).coerceAtMost(0.5)
    val centerX = (baseCenterX + camera.panX).mod(1.0)
    val centerY = (baseCenterY + camera.panY).coerceIn(halfHNorm, 1.0 - halfHNorm)
    val centerLon = centerX * 360.0 - 180.0
    val centerLat = worldYToLat(centerY * world, zoom)
    val centerWorldX = centerX * world
    val centerWorldY = centerY * world
    val topLeftWorldX = centerWorldX - widthPx / 2.0
    val topLeftWorldY = centerWorldY - heightPx / 2.0

    val numTiles = 1 shl zoom
    val minTileX = floor(topLeftWorldX / MAP_TILE_SIZE).toInt()
    val maxTileX = floor((topLeftWorldX + widthPx - 1) / MAP_TILE_SIZE).toInt()
    val minTileY = floor(topLeftWorldY / MAP_TILE_SIZE).toInt().coerceIn(0, numTiles - 1)
    val maxTileY = floor((topLeftWorldY + heightPx - 1) / MAP_TILE_SIZE).toInt().coerceIn(0, numTiles - 1)

    val allTiles = buildList {
        for (ty in minTileY..maxTileY) {
            for (tx in minTileX..maxTileX) {
                val wrappedX = ((tx % numTiles) + numTiles) % numTiles
                val dx = (tx * MAP_TILE_SIZE - topLeftWorldX).roundToInt()
                val dy = (ty * MAP_TILE_SIZE - topLeftWorldY).roundToInt()
                add(ViewportTile(TileCoord(zoom, wrappedX, ty), dx, dy))
            }
        }
    }
    val tiles = if (allTiles.size <= MAP_MAX_TILES) {
        allTiles
    } else {
        val midX = widthPx / 2.0
        val midY = heightPx / 2.0
        allTiles.sortedBy { tile ->
            val cx = tile.dx + MAP_TILE_SIZE / 2.0
            val cy = tile.dy + MAP_TILE_SIZE / 2.0
            hypot(cx - midX, cy - midY)
        }.take(MAP_MAX_TILES)
    }

    val rawPins = located.map { (index, lat, lon) ->
        var rawDx = lonToWorldX(normalizeLon(lon), zoom) - centerWorldX
        if (rawDx > halfWorld) rawDx -= world
        if (rawDx < -halfWorld) rawDx += world
        val px = widthPx / 2.0 + rawDx
        val py = heightPx / 2.0 + (latToWorldY(lat, zoom) - centerWorldY)
        RawPin(index, px, py)
    }
    val separated = separateOverlappingPins(rawPins, widthPx, heightPx)
    val pins = separated.map { pin ->
        val inView = pin.rawX in 0.0..widthPx.toDouble() && pin.rawY in 0.0..heightPx.toDouble()
        val xRatio = (pin.x / widthPx.toDouble()).toFloat().let { if (inView) it.coerceIn(0f, 1f) else it }
        val yRatio = (pin.y / heightPx.toDouble()).toFloat().let { if (inView) it.coerceIn(0f, 1f) else it }
        ProjectedPin(pin.index, xRatio, yRatio, inView)
    }

    return MapViewport(
        centerLat = centerLat,
        centerLon = centerLon,
        zoom = zoom,
        baseZoom = baseZoom,
        widthPx = widthPx,
        heightPx = heightPx,
        tiles = tiles,
        pins = pins,
    )
}

private data class RawPin(val index: Int, val x: Double, val y: Double, val rawX: Double = x, val rawY: Double = y)

private fun separateOverlappingPins(pins: List<RawPin>, widthPx: Int, heightPx: Int): List<RawPin> {
    if (pins.size <= 1) return pins
    val result = pins.toMutableList()
    val visited = BooleanArray(pins.size)
    val maxRadius = (minOf(widthPx, heightPx) * 0.22).coerceAtLeast(0.0)

    for (i in pins.indices) {
        if (visited[i]) continue
        val cluster = mutableListOf<Int>()
        val queue = ArrayDeque<Int>()
        queue.add(i)
        visited[i] = true
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            cluster.add(cur)
            for (j in pins.indices) {
                if (!visited[j] && hypot(pins[cur].x - pins[j].x, pins[cur].y - pins[j].y) < OVERLAP_DISTANCE_PX) {
                    visited[j] = true
                    queue.add(j)
                }
            }
        }
        if (cluster.size <= 1) continue
        // Deterministic ordering by place index so pin positions never jump between renders.
        cluster.sortBy { pins[it].index }
        val cx = cluster.map { pins[it].x }.average()
        val cy = cluster.map { pins[it].y }.average()
        val radius = (16.0 + 3.0 * cluster.size.coerceAtMost(8)).coerceAtMost(maxRadius)
        cluster.forEachIndexed { slot, pinIdx ->
            val angle = -PI / 2.0 + (2.0 * PI * slot / cluster.size)
            val p = pins[pinIdx]
            result[pinIdx] = p.copy(
                x = (cx + cos(angle) * radius).coerceIn(0.0, widthPx.toDouble()),
                y = (cy + sin(angle) * radius).coerceIn(0.0, heightPx.toDouble()),
            )
        }
    }
    return result
}

private fun shortestLonSpan(longitudes: List<Double>): Pair<Double, Double> {
    val sorted = longitudes.sorted()
    if (sorted.size == 1) return sorted.first() to sorted.first()
    var maxGap = (sorted.first() + 360.0) - sorted.last()
    var minLon = sorted.first()
    var maxLon = sorted.last()
    for (i in 0 until sorted.lastIndex) {
        val gap = sorted[i + 1] - sorted[i]
        if (gap > maxGap) {
            maxGap = gap
            minLon = sorted[i + 1]
            maxLon = sorted[i] + 360.0
        }
    }
    return minLon to maxLon
}

private fun normalizeLon(lon: Double): Double {
    var v = lon
    while (v > 180.0) v -= 360.0
    while (v < -180.0) v += 360.0
    return v
}

private fun worldSize(zoom: Int): Double = MAP_TILE_SIZE * 2.0.pow(zoom)

private fun lonToWorldX(lon: Double, zoom: Int): Double =
    ((lon + 180.0) / 360.0) * worldSize(zoom)

private fun latToWorldY(lat: Double, zoom: Int): Double {
    val clamped = lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
    val rad = Math.toRadians(clamped)
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * worldSize(zoom)
}

private fun worldYToLat(y: Double, zoom: Int): Double {
    val n = PI - 2.0 * PI * y / worldSize(zoom)
    return Math.toDegrees(atan(sinh(n)))
}
