package ai.sovra.remote.protocol

import kotlin.math.hypot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun placesFixture(name: String): String =
    checkNotNull(ChatPlacesTest::class.java.getResource("/fixtures/$name")).readText()

class ChatPlacesTest {
    @Test
    fun parsesSharedFixtureAndKeepsPlacesOnlyMessageVisible() {
        val snapshot = checkNotNull(parseInspect(Json.parseToJsonElement(placesFixture("chat-places-inspect.json"))))
        assertEquals("places-chat", snapshot.chatSession)
        val message = transcript(snapshot).messages.single()
        assertEquals("places-msg-1", message.id)
        assertFalse(message.fromYou)
        assertEquals("", message.text)
        assertEquals(3, message.places.size)

        val first = message.places[0]
        assertEquals("The Warehouse Gym – Jumeirah Park", first.name)
        assertEquals("Jumeirah Park", first.area)
        assertEquals("Pavilion branch, about 10–15 minutes from JBR.", first.description)
        assertEquals(25.0422, first.latitude!!, 1e-6)
        assertEquals(55.1494, first.longitude!!, 1e-6)
        assertTrue(first.hasCoordinates)

        val second = message.places[1]
        assertEquals("The Warehouse Gym – Springs Souk", second.name)
        assertEquals(25.0595, second.latitude!!, 1e-6)
        assertEquals(55.1972, second.longitude!!, 1e-6)
        assertTrue(second.hasCoordinates)

        val third = message.places[2]
        assertEquals("Boat Avenue", third.name)
        assertEquals("Cherngtalay", third.area)
        assertEquals("Local shops and cafés.", third.description)
        assertNull(third.latitude)
        assertNull(third.longitude)
        assertFalse(third.hasCoordinates)
    }

    @Test
    fun validatesCoordinatesRejectsStringsAndBooleansAndCapsAt24() {
        val raw = buildJsonArray {
            // Invalid names dropped
            add(buildJsonObject { put("name", "") })
            add(buildJsonObject { put("name", "   ") })
            add(buildJsonObject { put("name", 123) })
            // Valid located
            add(buildJsonObject {
                put("name", "Valid Place")
                put("area", "Area 1")
                put("description", "Desc")
                put("latitude", -33.8688)
                put("longitude", 151.2093)
            })
            // Partial coordinates -> unlocated
            add(buildJsonObject {
                put("name", "Lat Only")
                put("latitude", 25.0)
            })
            add(buildJsonObject {
                put("name", "Lon Only")
                put("longitude", 55.0)
            })
            // Out of range -> unlocated
            add(buildJsonObject {
                put("name", "Lat Too High")
                put("latitude", 90.01)
                put("longitude", 0.0)
            })
            add(buildJsonObject {
                put("name", "Lon Too Low")
                put("latitude", 0.0)
                put("longitude", -180.01)
            })
            // JSON strings and booleans must NOT be parsed as numbers
            add(buildJsonObject {
                put("name", "String Coords")
                put("latitude", "25.0422")
                put("longitude", "55.1494")
            })
            add(buildJsonObject {
                put("name", "Boolean Coords")
                put("latitude", true)
                put("longitude", false)
            })
            // Extra read-only-ignored fields
            add(buildJsonObject {
                put("name", "Boundary Valid")
                put("latitude", -90.0)
                put("longitude", 180.0)
                put("url", "https://example.com")
                put("action_id", "bad")
            })
        }
        val parsed = chatPlaces(raw)
        assertEquals(8, parsed.size)
        assertTrue(parsed[0].hasCoordinates)
        for (idx in 1..6) {
            assertFalse("expected unlocated for ${parsed[idx].name}", parsed[idx].hasCoordinates)
            assertNull(parsed[idx].latitude)
            assertNull(parsed[idx].longitude)
        }
        assertTrue(parsed[7].hasCoordinates)
        assertEquals(-90.0, parsed[7].latitude!!, 0.0)
        assertEquals(180.0, parsed[7].longitude!!, 0.0)

        // Non-array inputs return emptyList
        assertTrue(chatPlaces(null).isEmpty())
        assertTrue(chatPlaces(Json.parseToJsonElement("""{"name":"NotArray"}""")).isEmpty())

        // Cap at 24 places
        val thirty = JsonArray((1..30).map { i ->
            buildJsonObject {
                put("name", "Place $i")
                put("latitude", 25.0 + i * 0.001)
                put("longitude", 55.0 + i * 0.001)
            }
        })
        val capped = chatPlaces(thirty)
        assertEquals(MAX_CHAT_PLACES, capped.size)
        assertEquals("Place 1", capped.first().name)
        assertEquals("Place 24", capped.last().name)
    }

    @Test
    fun chatUpdateExtractsAndMergesPlacesWithoutOverwritingUserMessages() {
        val page = Json.parseToJsonElement("""
            {
              "chat": "places-chat",
              "messages": [
                {
                  "from": "you",
                  "id": "u-1",
                  "text": "Where should I go?",
                  "places": [{"name": "Ignored User Place", "latitude": 1.0, "longitude": 2.0}]
                },
                {
                  "from": "sovra",
                  "id": "places-msg-1",
                  "text": "Try these gyms.",
                  "places": [
                    {
                      "name": "The Warehouse Gym – Jumeirah Park",
                      "area": "Jumeirah Park",
                      "description": "Pavilion branch",
                      "latitude": 25.0422,
                      "longitude": 55.1494
                    }
                  ]
                },
                {
                  "from": "sovra",
                  "id": "research-42-closing",
                  "text": "Full closing report",
                  "places": [
                    {"name": "Boat Avenue", "area": "Cherngtalay", "description": "Shops"}
                  ]
                }
              ]
            }
        """.trimIndent())
        val update = checkNotNull(parseChatUpdate("places-chat", page))
        assertFalse(update.placesByMessageId.containsKey("u-1"))
        assertEquals(1, update.placesByMessageId["places-msg-1"]?.size)

        val seen = Transcript(
            messages = listOf(
                Message("u-1", fromYou = true, text = "Where should I go?"),
                Message("places-msg-1", fromYou = false, text = "Try these gyms."),
                Message("research-42-closing", fromYou = false, text = "Full…"),
            ),
            earlier = false,
            working = null,
        )
        val merged = update.complete(seen)
        assertTrue(merged.messages[0].places.isEmpty())
        assertEquals("The Warehouse Gym – Jumeirah Park", merged.messages[1].places.single().name)
        assertEquals("Full closing report", merged.messages[2].text)
        assertEquals("Boat Avenue", merged.messages[2].places.single().name)
    }

    @Test
    fun viewportReturnsNullWhenNoLocatedPlacesOrInvalidSize() {
        val unlocated = listOf(ChatPlace("Boat Avenue", "Cherngtalay", "Local shops"))
        assertNull(computeMapViewport(unlocated, 640, 360))
        assertNull(computeMapViewport(emptyList(), 640, 360))
        val located = listOf(ChatPlace("One", latitude = 25.0422, longitude = 55.1494))
        assertNull(computeMapViewport(located, 0, 360))
        assertNull(computeMapViewport(located, 640, 0))
    }

    @Test
    fun singlePlaceCentersAtDefaultZoomAndClampsZoomBounds() {
        val places = listOf(ChatPlace("Gym", latitude = 25.0422, longitude = 55.1494))
        val vp = checkNotNull(computeMapViewport(places, 640, 360))
        assertEquals(MAP_DEFAULT_SINGLE_ZOOM, vp.zoom)
        assertEquals(25.0422, vp.centerLat, 1e-5)
        assertEquals(55.1494, vp.centerLon, 1e-5)
        assertTrue(vp.tiles.isNotEmpty())
        assertTrue(vp.tiles.size <= MAP_MAX_TILES)
        val pin = vp.pins.single()
        assertEquals(0, pin.index)
        assertTrue(pin.inView)
        assertEquals(0.5f, pin.xRatio, 0.01f)
        assertEquals(0.5f, pin.yRatio, 0.01f)

        val zoomedIn = checkNotNull(computeMapViewport(places, 640, 360, zoomDelta = 10))
        assertEquals(MAP_MAX_ZOOM, zoomedIn.zoom)
        val zoomedOut = checkNotNull(computeMapViewport(places, 640, 360, zoomDelta = -50))
        assertEquals(MAP_MIN_ZOOM, zoomedOut.zoom)
    }

    @Test
    fun multiplePlacesFitInViewAndAntimeridianTakesShortestSpan() {
        val snapshot = checkNotNull(parseInspect(Json.parseToJsonElement(placesFixture("chat-places-inspect.json"))))
        val places = snapshot.elements.single().places
        val vp = checkNotNull(computeMapViewport(places, 640, 360))
        assertEquals(2, vp.pins.size)
        assertEquals(listOf(0, 1), vp.pins.map { it.index })
        assertTrue(vp.pins.all { it.inView && it.xRatio in 0f..1f && it.yRatio in 0f..1f })
        assertTrue(vp.tiles.size in 1..MAP_MAX_TILES)

        // Antimeridian pair: +179.5 and -179.5 are only 1° apart across the date line!
        val cross = listOf(
            ChatPlace("West", latitude = 0.0, longitude = 179.5),
            ChatPlace("East", latitude = 0.0, longitude = -179.5),
        )
        val crossVp = checkNotNull(computeMapViewport(cross, 640, 360))
        assertTrue("expected tight zoom across antimeridian, got ${crossVp.zoom}", crossVp.zoom >= 8)
        assertTrue(kotlin.math.abs(crossVp.centerLon) >= 179.9)
        assertTrue(crossVp.pins.all { it.inView && it.xRatio in 0f..1f && it.yRatio in 0f..1f })
        assertTrue(crossVp.tiles.all { it.coord.x in 0 until (1 shl crossVp.zoom) })
    }

    @Test
    fun overlappingPinsAreDeterministicallySeparatedAndTileCountIsCapped() {
        val stacked = listOf(
            ChatPlace("A", latitude = 25.0422, longitude = 55.1494),
            ChatPlace("B", latitude = 25.0422, longitude = 55.1494),
            ChatPlace("C", latitude = 25.0422, longitude = 55.1494),
        )
        val vp1 = checkNotNull(computeMapViewport(stacked, 640, 360))
        val vp2 = checkNotNull(computeMapViewport(stacked, 640, 360))
        assertEquals(vp1.pins, vp2.pins)
        assertTrue(vp1.pins.all { it.inView && it.xRatio in 0f..1f && it.yRatio in 0f..1f })
        for (i in vp1.pins.indices) {
            for (j in i + 1 until vp1.pins.size) {
                val dx = (vp1.pins[i].xRatio - vp1.pins[j].xRatio) * 640f
                val dy = (vp1.pins[i].yRatio - vp1.pins[j].yRatio) * 360f
                assertTrue("pins $i and $j should be separated, dist=${hypot(dx, dy)}", hypot(dx, dy) >= 20f)
            }
        }

        // Very large viewport caps tile count at MAP_MAX_TILES
        val huge = checkNotNull(computeMapViewport(stacked, 4000, 3000))
        assertEquals(MAP_MAX_TILES, huge.tiles.size)
        assertNotNull(osmTileUrl(huge.tiles.first().coord))
    }

    @Test
    fun generatesExpectedUrlsAndGeoUris() {
        assertEquals(
            "https://tile.openstreetmap.org/15/21401/14019.png",
            osmTileUrl(TileCoord(15, 21401, 14019)),
        )
        assertEquals(
            "geo:25.0422,55.1494?q=25.0422,55.1494(The%20Warehouse%20Gym%20%26%20Spa)",
            geoUri(25.0422, 55.1494, "The Warehouse Gym & Spa"),
        )
        assertEquals(
            "https://www.openstreetmap.org/?mlat=25.042200&mlon=55.149400#map=16/25.042200/55.149400",
            osmPlaceUrl(25.0422, 55.1494),
        )
        assertEquals(
            "https://www.openstreetmap.org/?mlat=-33.868800&mlon=151.209300#map=18/-33.868800/151.209300",
            osmPlaceUrl(-33.8688, 151.2093, zoom = 25),
        )
        assertEquals("https://www.openstreetmap.org/copyright", OSM_COPYRIGHT_URL)
    }

    @Test
    fun mapCameraIsDefaultReflectsZoomAndPan() {
        assertTrue(MapCamera().isDefault)
        assertTrue(MapCamera(zoomDelta = 0, panX = 1e-13, panY = -1e-13).isDefault)
        assertFalse(MapCamera(zoomDelta = 1).isDefault)
        assertFalse(MapCamera(panX = 0.01).isDefault)
        assertFalse(MapCamera(panY = -0.01).isDefault)
    }

    @Test
    fun mapCameraPanByPixelsShiftsViewportWrapsAntimeridianAndClampsPoles() {
        val places = listOf(ChatPlace("Center", latitude = 0.0, longitude = 0.0))
        val baseVp = checkNotNull(computeMapViewport(places, 640, 360))
        assertEquals(MAP_DEFAULT_SINGLE_ZOOM, baseVp.baseZoom)

        // Dragging right by 100 px moves the map center left by 100 px, so the pin moves right by +100 px.
        val panned = MapCamera().panByPixels(dxPx = 100.0, dyPx = -50.0, zoom = baseVp.zoom)
        assertFalse(panned.isDefault)
        val pannedVp = checkNotNull(computeMapViewport(places, 640, 360, panned))
        val pin = pannedVp.pins.single()
        assertEquals((320.0 + 100.0) / 640.0, pin.xRatio.toDouble(), 0.005)
        assertEquals((180.0 - 50.0) / 360.0, pin.yRatio.toDouble(), 0.005)

        // Antimeridian wrap keeps panX inside [-0.5, 0.5).
        val worldAtZ1 = (1 shl MAP_MIN_ZOOM) * MAP_TILE_SIZE.toDouble()
        val wrappedPos = MapCamera(panX = 0.45).panByPixels(dxPx = -0.2 * worldAtZ1, dyPx = 0.0, zoom = MAP_MIN_ZOOM)
        assertEquals(-0.35, wrappedPos.panX, 1e-9)
        val wrappedNeg = MapCamera(panX = -0.45).panByPixels(dxPx = 0.2 * worldAtZ1, dyPx = 0.0, zoom = MAP_MIN_ZOOM)
        assertEquals(0.35, wrappedNeg.panX, 1e-9)

        // Pole clamping keeps viewport within Web Mercator bounds and panY within [-1, 1].
        val clampedSouth = MapCamera(panY = 0.9).panByPixels(dxPx = 0.0, dyPx = -worldAtZ1, zoom = MAP_MIN_ZOOM)
        assertEquals(1.0, clampedSouth.panY, 0.0)
        val clampedNorth = MapCamera(panY = -0.9).panByPixels(dxPx = 0.0, dyPx = worldAtZ1, zoom = MAP_MIN_ZOOM)
        assertEquals(-1.0, clampedNorth.panY, 0.0)
        val northPlaces = listOf(ChatPlace("Far North", latitude = 80.0, longitude = 0.0))
        val northVp = checkNotNull(
            computeMapViewport(northPlaces, 640, 360, MapCamera(zoomDelta = -14, panY = -1.0)),
        )
        assertTrue(northVp.tiles.all { it.coord.y in 0 until (1 shl northVp.zoom) })
        assertTrue(northVp.centerLat < 85.05112878)
        val southVp = checkNotNull(
            computeMapViewport(northPlaces, 640, 360, MapCamera(zoomDelta = -14, panY = 1.0)),
        )
        assertTrue(southVp.tiles.all { it.coord.y in 0 until (1 shl southVp.zoom) })
        assertTrue(southVp.centerLat > -85.05112878)
    }

    @Test
    fun mapCameraZoomAroundPreservesFocalPointAndClampsZoomBounds() {
        val places = listOf(ChatPlace("Focus", latitude = 25.0422, longitude = 55.1494))
        val width = 640
        val height = 360
        val baseVp = checkNotNull(computeMapViewport(places, width, height))

        // Place the pin at an off-center cursor ratio (0.75, 0.25) before zooming.
        val cursorX = 0.75
        val cursorY = 0.25
        val shiftX = (cursorX - 0.5) * width
        val shiftY = (cursorY - 0.5) * height
        val initialCamera = MapCamera().panByPixels(dxPx = shiftX, dyPx = shiftY, zoom = baseVp.zoom)
        val beforeVp = checkNotNull(computeMapViewport(places, width, height, initialCamera))
        val beforePin = beforeVp.pins.single()
        assertEquals(cursorX, beforePin.xRatio.toDouble(), 0.005)
        assertEquals(cursorY, beforePin.yRatio.toDouble(), 0.005)

        // Zooming in around that off-center point keeps the pin under the cursor.
        val zoomedInCam = initialCamera.zoomAround(
            delta = 2,
            baseZoom = baseVp.baseZoom,
            cursorXRatio = cursorX,
            cursorYRatio = cursorY,
            widthPx = width,
            heightPx = height,
        )
        assertEquals(2, zoomedInCam.zoomDelta)
        val zoomedInVp = checkNotNull(computeMapViewport(places, width, height, zoomedInCam))
        assertEquals(baseVp.baseZoom + 2, zoomedInVp.zoom)
        val afterInPin = zoomedInVp.pins.single()
        assertEquals(cursorX, afterInPin.xRatio.toDouble(), 0.005)
        assertEquals(cursorY, afterInPin.yRatio.toDouble(), 0.005)

        // Zooming back out around the same cursor keeps the pin locked there.
        val zoomedOutCam = zoomedInCam.zoomAround(
            delta = -3,
            baseZoom = baseVp.baseZoom,
            cursorXRatio = cursorX,
            cursorYRatio = cursorY,
            widthPx = width,
            heightPx = height,
        )
        assertEquals(-1, zoomedOutCam.zoomDelta)
        val zoomedOutVp = checkNotNull(computeMapViewport(places, width, height, zoomedOutCam))
        val afterOutPin = zoomedOutVp.pins.single()
        assertEquals(cursorX, afterOutPin.xRatio.toDouble(), 0.005)
        assertEquals(cursorY, afterOutPin.yRatio.toDouble(), 0.005)

        // Clamping at MAP_MAX_ZOOM and MAP_MIN_ZOOM returns unchanged camera when already at limit.
        val atMax = MapCamera(zoomDelta = MAP_MAX_ZOOM - baseVp.baseZoom, panX = 0.1, panY = -0.05)
        assertEquals(atMax, atMax.zoomAround(1, baseVp.baseZoom, 0.2, 0.8, width, height))
        val atMin = MapCamera(zoomDelta = MAP_MIN_ZOOM - baseVp.baseZoom, panX = -0.1, panY = 0.05)
        assertEquals(atMin, atMin.zoomAround(-1, baseVp.baseZoom, 0.2, 0.8, width, height))
    }
}
