package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMediaTest {
    @Test
    fun classifiesMimeTypesAndFileExtensions() {
        assertEquals(ChatMediaKind.Audio, ChatMediaKind.fromMimeAndName("audio/wav", "clip.wav"))
        assertEquals(ChatMediaKind.Audio, ChatMediaKind.fromMimeAndName("application/octet-stream", "note.m4a"))
        assertEquals(ChatMediaKind.Video, ChatMediaKind.fromMimeAndName("video/x-matroska", "demo.mkv"))
        assertEquals(ChatMediaKind.Image, ChatMediaKind.fromMimeAndName("image/png", "shot.png"))
        assertEquals(ChatMediaKind.Diagram, ChatMediaKind.fromMimeAndName("image/svg+xml", "flow.svg"))
        assertEquals(ChatMediaKind.Pdf, ChatMediaKind.fromMimeAndName("application/pdf", "spec.pdf"))
        assertEquals(ChatMediaKind.Document, ChatMediaKind.fromMimeAndName("text/markdown", "report.md"))
        assertEquals(ChatMediaKind.Table, ChatMediaKind.fromMimeAndName("text/csv", "budget.csv"))
        assertEquals(ChatMediaKind.Code, ChatMediaKind.fromMimeAndName("application/octet-stream", "Main.kt"))
        assertEquals(ChatMediaKind.Webpage, ChatMediaKind.fromMimeAndName("text/html", "index.html"))
        assertEquals(ChatMediaKind.File, ChatMediaKind.fromMimeAndName("application/octet-stream", "archive.bin"))
    }

    @Test
    fun infersMimeForSavedOutputsInsteadOfOctetStream() {
        assertEquals("audio/wav", inferMimeFromName("Computer audio.wav"))
        assertEquals("application/pdf", inferMimeFromName("invoice.pdf"))
        assertEquals("image/png", inferMimeFromName("preview.png"))
        assertEquals("text/csv", inferMimeFromName("data.csv"))
        val pdfOut = SavedOutput("o1", "Invoice", "file", "invoice.pdf", 10L)
        assertEquals("application/pdf", pdfOut.mime)
        val htmlOut = SavedOutput("o2", "Site", "webpage", "site.html", 11L)
        assertEquals("text/html", htmlOut.mime)
        assertEquals(ChatMediaKind.Webpage, htmlOut.toMediaItem("chat-1").mediaKind)
    }

    @Test
    fun omitsOptionalFieldsInMediaRequest() {
        val artifactReq = mediaChunkRequest(
            source = ChatMediaSource.Artifact("art-1"),
            offset = 0,
            thumbnail = false,
        )
        assertEquals(
            """{"kind":"media","source_kind":"artifact","id":"art-1","offset":0}""",
            artifactReq.toString(),
        )
        val thumbReq = mediaChunkRequest(
            source = ChatMediaSource.Attachment("chat-1", "att-9"),
            offset = 512,
            thumbnail = true,
        )
        assertEquals(
            """{"kind":"media","source_kind":"attachment","scope_id":"chat-1","id":"att-9","offset":512,"thumbnail":true}""",
            thumbReq.toString(),
        )
    }

    @Test
    fun validatesMediaAndLibraryDataQueries() {
        assertNull(validateDataQuery(DataQuery.Media(ChatMediaSource.Recording("kitchen", "a.wav", 1L), offset = 0)))
        assertNotNull(validateDataQuery(DataQuery.Media("disk", id = "/etc/passwd", offset = 0)))
        assertNotNull(validateDataQuery(DataQuery.Media("artifact", id = "", offset = 0)))
        assertNotNull(validateDataQuery(DataQuery.Media("artifact", id = "a1", offset = -1)))
        assertNull(validateDataQuery(DataQuery.Library(offset = 0)))
        assertNotNull(validateDataQuery(DataQuery.Library(offset = -5)))
    }

    @Test
    fun parsesLibraryRecordingMetadata() {
        val payload = Json.parseToJsonElement(
            """
            {
              "projects": [],
              "items": [
                {
                  "kind": "recording",
                  "id": "rec-1",
                  "title": "Standup audio",
                  "detail": "123 KB",
                  "projects": ["kitchen"],
                  "origin": "kitchen",
                  "updated_at_ms": 1798219998000,
                  "recording_name": "2026-12-25T17-59-58.000 UTC - Computer audio.wav",
                  "recorded_at_ms": 1798219998000,
                  "mime": "audio/wav",
                  "media_kind": "audio",
                  "size_bytes": 125952
                },
                {
                  "kind": "document",
                  "id": "doc-1",
                  "title": "Notes",
                  "detail": "2 KB",
                  "projects": [],
                  "updated_at_ms": 100
                }
              ],
              "next_offset": null
            }
            """.trimIndent(),
        )
        val items = parseLibraryItems(payload)
        assertNotNull(items)
        assertEquals(2, items!!.size)
        val rec = items[0].recording
        assertNotNull(rec)
        assertEquals("2026-12-25T17-59-58.000 UTC - Computer audio.wav", rec!!.name)
        assertEquals(1798219998000L, rec.recordedAtMs)
        assertEquals("audio/wav", rec.mime)
        assertEquals(ChatMediaKind.Audio, rec.mediaKind)
        assertEquals(125952L, rec.sizeBytes)
        val mediaItem = rec.toMediaItem("kitchen", title = items[0].title, id = items[0].id)
        assertTrue(mediaItem.source is ChatMediaSource.Recording)
        assertNull(items[1].recording)
    }

    @Test
    fun parsesFormattedSizesDurationsAndExtensions() {
        assertEquals("512 B", formatMediaSize(512))
        assertEquals("123 KB", formatMediaSize(125952))
        assertEquals("1.5 MB", formatMediaSize(1_572_864))
        assertEquals("0:42", formatMediaDuration(42_000))
        assertEquals("1:02:03", formatMediaDuration(3_723_000))
        val bad = ChatMediaItem(
            id = "x",
            title = "Bad",
            fileName = "evil.wav/../../x",
            mime = "audio/wav",
            mediaKind = ChatMediaKind.Audio,
            source = ChatMediaSource.Artifact("x"),
        )
        assertEquals("wav", bad.safeExtension)
    }

    @Test
    fun parsesMarkdownFenceLanguage() {
        val blocks = parseBlocks("```kotlin title=Main.kt\nfun main() {}\n```\n\n```\nplain\n```")
        assertEquals(
            listOf(
                Block.Code("kotlin", "fun main() {}"),
                Block.Code(null, "plain"),
            ),
            blocks,
        )
    }

    @Test
    fun chatUpdateMergesMediaItemsOnBothUserAndAssistantMessages() {
        val mediaItem = ChatMediaItem(
            id = "m-1",
            title = "Voice note",
            fileName = "note.wav",
            mime = "audio/wav",
            mediaKind = ChatMediaKind.Audio,
            source = ChatMediaSource.Recording("p1", "note.wav", 123L),
        )
        val update = ChatUpdate(mediaItemsByMessage = mapOf("u1" to listOf(mediaItem), "a1" to listOf(mediaItem)))
        val seen = Transcript(
            messages = listOf(
                Message("u1", fromYou = true, text = "Listen"),
                Message("a1", fromYou = false, text = "Got it"),
            ),
            earlier = false,
            working = null,
        )
        val merged = update.complete(seen)
        assertEquals(listOf(mediaItem), merged.messages[0].mediaItems)
        assertEquals(listOf(mediaItem), merged.messages[1].mediaItems)
        assertTrue(Json.parseToJsonElement("""{"x":1}""").jsonObject.containsKey("x"))
    }
}
