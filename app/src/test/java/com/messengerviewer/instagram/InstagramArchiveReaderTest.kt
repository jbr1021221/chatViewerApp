package com.messengerviewer.instagram

import com.messengerviewer.Message
import com.messengerviewer.unified.readUnifiedMessenger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.StringReader
import java.util.concurrent.CancellationException

class InstagramArchiveReaderTest {
    private val fixture = generateSequence(File(".").canonicalFile) { it.parentFile }
        .map { it.resolve("test-fixtures/instagram-import/export") }
        .first(File::isDirectory)
    private val inbox = fixture.resolve("your_instagram_activity/messages/inbox")

    private fun part(number: Int, thread: String = "synthetic_chat_001") =
        InstagramArchivePart(number) { inbox.resolve("$thread/message_$number.json").bufferedReader() }

    @Test fun mergesNewestFirstPartsAndKeepsMediaAndShares() {
        val result = readInstagramConversation(listOf(part(2), part(1)))
        val chat = checkNotNull(result.archive)
        assertTrue(result.unreadableParts.isEmpty())
        assertEquals("Fixture Friend", chat.title)
        assertEquals(listOf("Fixture Owner", "Fixture Friend"), chat.participants)
        val messages = chat.messages
        assertEquals(10, messages.size)
        assertEquals(messages.map { it.effectiveTimestamp }.sorted(), messages.map { it.effectiveTimestamp })
        assertEquals("Plain synthetic text", messages.first().textContent)
        assertEquals("Already valid: Café — বাংলা 😀", messages[1].textContent)
        assertEquals("Café déjà vu ☕", messages[3].textContent)
        assertEquals("❤️", messages[3].reactions?.single()?.reaction)
        assertEquals("Fixture Owner", messages[3].reactions?.single()?.actor)
        assertEquals("link", messages[2].type)
        assertTrue(messages[2].textContent.orEmpty().contains("https://example.invalid/fixture-post"))
        assertEquals("Synthetic reel\nhttps://www.instagram.com/reel/SyntheticExample/", messages[8].textContent)
        assertTrue(messages[4].isUnsent)
        assertNull(messages[4].textContent)
        assertTrue(messages[4].getAllMediaItems().isEmpty())

        val media = listOf(
            checkNotNull(messages[9].effectivePhotos).single(),
            checkNotNull(messages[7].effectiveVideos).single(),
            checkNotNull(messages[6].effectiveAudio).single()
        )
        assertEquals(listOf("sample.jpg", "sample.mp4", "sample.mp3"),
            media.map { it.effectiveUri.substringAfterLast('/') })
        assertTrue(media.all { fixture.resolve(it.effectiveUri).isFile })
        assertFalse(fixture.resolve(checkNotNull(messages[5].effectivePhotos).single().effectiveUri).exists())
    }

    @Test fun previewsUseNewestTimestampAcrossPartsAndReportUnreadableParts() {
        val broken = InstagramArchivePart(3) { StringReader("""{"messages":[""") }
        val result = readInstagramPreview(listOf(part(2), broken, part(1)), "fallback")
        val preview = checkNotNull(result.archive)
        assertEquals(listOf(3), result.unreadableParts)
        assertEquals(10, preview.count)
        assertEquals("Fixture Friend", preview.title)
        assertEquals("📎 Media", preview.text)
        val timeline = checkNotNull(readInstagramConversation(listOf(part(1), part(2))).archive)
        assertEquals(timeline.messages.last().effectiveTimestamp, preview.timestamp)
    }

    @Test fun emptyArchiveIsDistinctFromMalformedAndCorruptPartsAreAtomic() {
        val empty = listOf(part(1, "synthetic_empty_002"))
        assertTrue(checkNotNull(readInstagramConversation(empty).archive).messages.isEmpty())
        assertEquals(0, checkNotNull(readInstagramPreview(empty, "fallback").archive).count)

        val malformed = listOf(part(1, "synthetic_corrupt_003"))
        val invalid = readInstagramConversation(malformed)
        assertNull(invalid.archive)
        assertEquals(listOf(1), invalid.unreadableParts)
        assertNull(readInstagramPreview(malformed, "fallback").archive)

        val truncatedAfterMessage = InstagramArchivePart(3) {
            StringReader("""{"messages":[{"sender_name":"Fixture","timestamp_ms":10}]""")
        }
        val missing = InstagramArchivePart(4) { null }
        val unrelatedJson = InstagramArchivePart(5) { StringReader("""{"title":"No messages field"}""") }
        val partial = readInstagramConversation(listOf(truncatedAfterMessage, part(1), missing, unrelatedJson))
        assertEquals(listOf(3, 4, 5), partial.unreadableParts)
        assertEquals(6, checkNotNull(partial.archive).messages.size)
    }

    @Test fun preservesDistinctAndRepeatedRecordsAtTiedTimestamps() {
        fun sample(number: Int, text: String) = InstagramArchivePart(number) {
            StringReader("""{"messages":[{"timestamp_ms":10,"content":"$text"},{"timestamp_ms":10,"content":"$text"}]}""")
        }
        val result = readInstagramConversation(listOf(sample(10, "third"), sample(2, "second"), sample(1, "first")))
        assertEquals(listOf("first", "first", "second", "second", "third", "third"),
            checkNotNull(result.archive).messages.map(Message::textContent))
        assertEquals(10, instagramPartNumber("message_10.json"))
        assertNull(instagramPartNumber("message_0.json"))
        assertNull(instagramPartNumber("metadata.json"))
    }

    @Test fun repairsOnlyValidUtf8ByteSequences() {
        assertEquals("Already valid: Café — বাংলা 😀", repairInstagramText("Already valid: Café — বাংলা 😀"))
        assertEquals("বাংলা Café ❤️", repairInstagramText("বাংলা Caf\u00c3\u00a9 \u00e2\u009d\u00a4\u00ef\u00b8\u008f"))
        assertEquals("\u00ed\u00a0\u0080 and \u00c3?", repairInstagramText("\u00ed\u00a0\u0080 and \u00c3?"))
    }

    @Test fun unsentMarkerSuppressesStaleContentAndMessengerReaderKeepsItsMapping() {
        val input = """{"participants":[{"name":"First"},{"name":"Last"}],"messages":[
            {"sender_name":"First","timestamp_ms":100,"is_unsent":true,"content":"Synthetic stale text",
             "photos":[{"uri":"synthetic.jpg"}]},
            {"sender_name":"Last","timestamp_ms":110,"isUnsent":true},
            {"timestamp_ms":120,"share":{"link":"file:///private","share_text":"Synthetic caption"}},
            {"timestamp_ms":130,"photos":[null,{"uri":null}],"reactions":[null,{"reaction":null}]}
        ]}"""
        val instagram = readInstagramConversation(listOf(InstagramArchivePart(1) { StringReader(input) }))
        val messages = checkNotNull(instagram.archive).messages
        assertTrue(messages.take(2).all { it.isUnsent && it.textContent == null && !it.hasMedia() })
        assertEquals("Synthetic caption", messages[2].textContent)
        assertEquals("Generic", messages[2].type)
        assertTrue(messages[3].getAllMediaItems().isEmpty())
        assertTrue(messages[3].reactions.orEmpty().isEmpty())

        val messenger = mutableListOf<Message>()
        val last = readUnifiedMessenger(StringReader(input), onMessage = messenger::add)
        assertEquals("Last", last)
        assertFalse(messenger[0].isUnsent)
        assertNotNull(messenger[0].textContent)
        assertTrue(messenger[1].isUnsent)
        assertNull(messenger[2].textContent)
    }

    @Test fun mediaResolutionPrefersExactPathsAndOnlyFallsBackToUniqueBasenames() {
        val index = InstagramMediaIndex(mapOf(
            "photos/shared.jpg" to "photo", "videos/shared.jpg" to "video",
            "photos/unique.jpg" to "unique", "photos/Café.jpg" to "accented",
            "root.jpg" to "root", "photos/root.jpg" to "other root"
        ))
        assertEquals("photo", index.resolve("your_instagram_activity/messages/inbox/thread/photos/shared.jpg"))
        assertEquals("video", index.resolve("videos/shared.jpg"))
        assertEquals("unique", index.resolve("older/export/unique.jpg"))
        assertEquals("accented", index.resolve("photos/Caf\u00c3\u00a9.jpg"))
        assertEquals("root", index.resolve("root.jpg"))
        assertNull(index.resolve("unknown/shared.jpg"))
        assertNull(index.resolve("../photos/unique.jpg"))
        assertNull(index.resolve("https://example.invalid/photos/unique.jpg"))
        assertNull(index.resolve("photos/missing.jpg"))
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotReportedAsCorruption() {
        var checks = 0
        readInstagramConversation(listOf(part(1))) {
            if (++checks > 1) throw CancellationException()
        }
    }
}
