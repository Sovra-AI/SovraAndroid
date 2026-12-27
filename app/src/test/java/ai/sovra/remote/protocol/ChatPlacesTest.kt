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
}
