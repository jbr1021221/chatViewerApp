package com.messengerviewer.instagram

import com.messengerviewer.Message
import com.messengerviewer.isMessengerArchiveFile
import com.messengerviewer.readPreview
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.unified.UnifiedMediaType
import com.messengerviewer.unified.UnifiedSource
import com.messengerviewer.unified.buildUnifiedInstagramRows
import com.messengerviewer.unified.readUnifiedMessenger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.Reader
import java.io.StringReader

class InstagramReelsImportTest {
    private val fixture = generateSequence(File(".").canonicalFile) { it.parentFile }
        .map { it.resolve("test-fixtures/instagram-real-layout") }
        .first(File::isDirectory)
    private val export = fixture.resolve("export")
    private val messages = export.resolve("your_instagram_activity/messages")
    private val inbox = messages.resolve("inbox")
    private val thread = inbox.resolve("synthetic_thread_1001")

    private fun part(number: Int, folder: File = thread) =
        InstagramArchivePart(number) { folder.resolve("message_$number.json").bufferedReader() }

    @Test fun richerSplitExportRetainsRawDataAndUsesTypedMediaAndShares() {
        val archive = checkNotNull(readInstagramConversation(listOf(part(2), part(1))).archive)
        assertEquals(43, archive.rawMessages.size)
        assertEquals(41, archive.messages.size)
        assertEquals(2, archive.hiddenReactionNotices)
        assertEquals(2, archive.keptReactionNotices)
        assertEquals(mapOf(
            InstagramShareKind.REEL to 20, InstagramShareKind.POST to 3, InstagramShareKind.STORY to 1,
            InstagramShareKind.GIF to 1, InstagramShareKind.OTHER to 1
        ), archive.messages.mapNotNull(Message::shareKind).groupingBy { it }.eachCount())

        val share = archive.messages.first { it.shareKind == InstagramShareKind.REEL }
        assertTrue(share.shareText.orEmpty().contains("café বাংলা 😂"))
        assertEquals("synthetic_créator", share.shareOwner)
        assertEquals(listOf(0L, 192L), archive.messages.mapNotNull(Message::callDurationSeconds).sorted())
        assertEquals(1, archive.messages.count(Message::isAttachmentOmitted))
        assertEquals(1, archive.messages.count(Message::isUnsent))
        assertTrue(archive.messages.any { it.textContent?.contains("Café déjà vu বাংলা 😂") == true })
        assertEquals(archive.messages.map { it.effectiveTimestamp }.sorted(),
            archive.messages.map { it.effectiveTimestamp })
        assertEquals(listOf("Synthetic first tied message", "Synthetic second tied message"),
            archive.messages.filter { it.effectiveTimestamp == 1749733250000L }.map(Message::textContent))

        val media = InstagramMediaIndex(thread.walkTopDown().filter(File::isFile).associateBy { it.relativeTo(thread).invariantSeparatorsPath })
        val source = UnifiedSource("test", ChatPlatform.INSTAGRAM, "test", "Instagram 1")
        val unified = buildUnifiedInstagramRows(archive.messages, source) { media.resolve(it)?.path }
        val mediaRows = unified.filter { it.mediaType != UnifiedMediaType.NONE }
        assertEquals(mapOf(UnifiedMediaType.IMAGE to 2, UnifiedMediaType.VIDEO to 1, UnifiedMediaType.AUDIO to 1),
            mediaRows.groupingBy { it.mediaType }.eachCount())
        assertTrue(mediaRows.filter { it.mediaType == UnifiedMediaType.AUDIO || it.mediaType == UnifiedMediaType.VIDEO }
            .all { it.mediaUri?.endsWith(".mp4") == true })
        assertEquals(1, mediaRows.count { it.mediaUri == null })
        val rawIds = buildUnifiedInstagramRows(archive.rawMessages, source) { null }.map { it.id }
        assertEquals(43, rawIds.distinct().size)
    }

    @Test fun reactionBudgetMatchesActorAndEmojiAndIsSharedAcrossParts() {
        val first = InstagramArchivePart(1) { StringReader("""{"messages":[
            {"sender_name":"Sample A","timestamp_ms":9,"content":"Sample A reacted 🔥 to your message"},
            {"sender_name":"Sample A","timestamp_ms":8,"content":"Sample A reacted 🔥 to your message"},
            {"sender_name":"Sample A","timestamp_ms":7,"content":"Sample A reacted 😀 to your message"},
            {"sender_name":"Sample B","timestamp_ms":6,"content":"Sample B reacted 🔥 to your message"},
            {"sender_name":"Sample A","timestamp_ms":5,"content":"Sample A liked a message"}
        ]}""") }
        val second = InstagramArchivePart(2) { StringReader("""{"messages":[
            {"sender_name":"Sample C","timestamp_ms":1,"content":"Synthetic target",
                "reactions":[{"actor":"Sample A","reaction":"🔥"},{"actor":"Sample A","reaction":"❤️"}]}
        ]}""") }
        val parts = listOf(second, first)
        val archive = checkNotNull(readInstagramConversation(parts).archive)
        val summary = checkNotNull(readInstagramSummary(parts, "fallback", ::readInstagramPartPreview).archive)
        assertEquals(2, archive.hiddenReactionNotices)
        assertEquals(3, archive.keptReactionNotices)
        assertEquals(archive.hiddenReactionNotices, summary.hiddenReactionNotices)
        assertEquals(archive.keptReactionNotices, summary.keptReactionNotices)
        assertEquals(listOf(1L, 6L, 7L, 8L), archive.messages.map { it.effectiveTimestamp })
        assertEquals(archive.messages.size, summary.preview.count)
        assertEquals(8L, summary.preview.timestamp)
    }

    @Test fun shortPrefixStopsBeforeLargeBodyAndExactSummaryHandlesUnsortedData() {
        val records = 30000
        lateinit var prefixInput: GeneratedReader
        val prefix = readInstagramPrefix(InstagramArchivePart(1) {
            GeneratedReader(largeArchive(records)).also { prefixInput = it }
        })
        assertNotNull(prefix)
        assertNull(prefix?.title)
        assertTrue(prefixInput.charsRead < 2048)
        assertTrue(prefixInput.closed)

        val summary = checkNotNull(readInstagramSummary(
            listOf(InstagramArchivePart(1) { GeneratedReader(largeArchive(records)) }), "fallback", ::readInstagramPartPreview
        ).archive)
        assertEquals(records, summary.preview.count)
        assertEquals(records.toLong(), summary.preview.timestamp)
        assertEquals(1L, summary.firstTimestamp)
        assertEquals("Synthetic Group", summary.preview.title)
    }

    @Test fun conversationDiscoveryRespectsSectionsDepthAndDirectPicks() {
        fun discover(folder: File) = discoverInstagram(InstagramEntry(folder, folder.name, true)) { directory ->
            assertTrue(directory.isDirectory)
            directory.listFiles().orEmpty().map { InstagramEntry(it, it.name, it.isDirectory) }
        }
        val fromMessages = discover(messages)
        assertTrue(fromMessages.canInferOwner)
        assertEquals(3, fromMessages.threads.count { it.section == InstagramSection.INBOX })
        assertEquals(1, fromMessages.threads.count { it.section == InstagramSection.REQUESTS })
        assertEquals(3, discover(inbox).threads.size)
        assertEquals(fromMessages, discover(export))
        val fromSingle = discover(thread)
        assertFalse(fromSingle.canInferOwner)
        assertEquals(2, fromSingle.threads.single().parts.size)
        assertFalse(discover(messages.resolve("message_requests")).canInferOwner)

        fun depth(number: Int): InstagramSelection<String> {
            val folders = (0 until number).map { "level$it" } + listOf("messages", "inbox", "thread")
            return discoverInstagram(InstagramEntry(folders.first(), folders.first(), true)) { folder ->
                val child = folders.getOrNull(folders.indexOf(folder) + 1)
                if (child == null) listOf(InstagramEntry("part", "message_1.json", false))
                else listOf(InstagramEntry(child, child, true))
            }
        }
        assertEquals(1, depth(4).threads.size)
        assertTrue(depth(5).threads.isEmpty())
    }

    @Test fun ownerRequiresStrongUniqueEvidenceAndNeverGuessesFromSingleChat() {
        val single = listOf("Synthetic Account", "Synthetic Peer")
        assertNull(inferInstagramOwner(listOf(single)))
        assertNull(inferInstagramOwner(List(8) { single }))
        assertNull(inferInstagramOwner((1..8).map { listOf("Synthetic Account $it", "Instagram User") }))
        val chats = (1..6).map { listOf("Synthetic Account", "Synthetic Peer $it") } +
            listOf(listOf("Another account", "Synthetic Peer 7"))
        assertEquals("Synthetic Account", inferInstagramOwner(chats))
        assertEquals("Synthetic Peer", instagramDisplayTitle("Synthetic title", single, single.first(), "fallback"))
    }

    @Test fun exactFolderMediaPrecedesFallbackAndAmbiguityCannotTriggerRelink() {
        val index = InstagramMediaIndex(listOf(
            "photos/shared.jpg" to 1, "copies/shared.jpg" to 2,
            "other/unique.mp4" to 3, "a/duplicate.mp4" to 4, "b/duplicate.mp4" to 5,
            "audio/two.mp4" to 6, "audio/two.mp4" to 7
        ))
        assertEquals(1, index.resolve("export/inbox/thread/photos/shared.jpg"))
        assertEquals(3, index.resolve("export/inbox/thread/audio/unique.mp4"))
        assertNull(index.resolve("export/inbox/thread/audio/duplicate.mp4") { error("ambiguous") })
        assertNull(index.resolve("export/inbox/thread/audio/two.mp4") { error("ambiguous") })
        assertNull(index.resolve("../audio/unique.mp4") { error("invalid") })
        assertEquals(9, index.resolve("audio/missing.mp4") { 9 })
    }

    @Test fun messengerDirectListingAndSingleFileReaderKeepTheirExistingContract() {
        assertTrue(messages.listFiles().orEmpty().any { isMessengerArchiveFile(it.name, it.isDirectory) })
        assertFalse(isMessengerArchiveFile("thread.json", true))
        assertFalse(isMessengerArchiveFile("message.JSON", false))
        assertTrue(inbox.listFiles().orEmpty().none { isMessengerArchiveFile(it.name, it.isDirectory) })
        val direct = thread.listFiles().orEmpty().filter { isMessengerArchiveFile(it.name, it.isDirectory) }
        assertEquals(2, direct.size)
        val selected = direct.single { it.name == "message_1.json" }
        val rows = mutableListOf<Message>()
        selected.bufferedReader().use { readUnifiedMessenger(it, onMessage = rows::add) }
        val legacyPreview = selected.bufferedReader().use { readPreview(it, "Legacy fallback") }
        assertEquals(35, rows.size)
        assertEquals(35, legacyPreview.count)
        assertEquals(rows.last().effectiveTimestamp, legacyPreview.timestamp)
        assertTrue(rows.first().effectiveTimestamp > legacyPreview.timestamp)
        assertTrue(rows.all { it.shareKind == null && it.callDurationSeconds == null })
    }

    @Test fun corruptPartDoesNotDiscardReadablePartsOrAccessPrivateFiles() {
        val malformed = fixture.resolve("malformed")
        val invalid = readInstagramConversation(listOf(part(1, malformed)))
        assertNull(invalid.archive)
        assertEquals(listOf(1), invalid.unreadableParts)
        val partial = readInstagramConversation(listOf(part(1),
            InstagramArchivePart(2) { malformed.resolve("message_1.json").bufferedReader() }))
        assertEquals(listOf(2), partial.unreadableParts)
        assertEquals(35, partial.archive?.messages?.size)
        assertNull(instagramShareKind("file:///synthetic"))
        assertEquals(InstagramShareKind.OTHER, instagramShareKind("https://instagram.com.example.invalid/reel/synthetic"))
    }

    private fun largeArchive(records: Int) = sequence {
        yield("""{"participants":[{"name":"Synthetic Account"}],"messages":[""")
        for (index in 1..records) {
            if (index > 1) yield(",")
            yield("""{"sender_name":"Synthetic Account","timestamp_ms":$index,"content":"Synthetic streaming test"}""")
        }
        yield("""],"title":"Synthetic Group"}""")
    }

    private class GeneratedReader(chunks: Sequence<String>) : Reader() {
        private val chunks = chunks.iterator()
        private var chunk = ""
        private var next = 0
        var charsRead = 0
            private set
        var closed = false
            private set

        override fun read(buffer: CharArray, offset: Int, length: Int): Int {
            var copied = 0
            while (copied < length) {
                if (next == chunk.length) {
                    if (!chunks.hasNext()) break
                    chunk = chunks.next()
                    next = 0
                }
                val take = minOf(length - copied, chunk.length - next)
                chunk.toCharArray(buffer, offset + copied, next, next + take)
                copied += take
                next += take
            }
            charsRead += copied
            return if (copied == 0 && length > 0) -1 else copied
        }

        override fun close() { closed = true }
    }
}
