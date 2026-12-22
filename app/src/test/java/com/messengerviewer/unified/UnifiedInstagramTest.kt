package com.messengerviewer.unified

import com.messengerviewer.Message
import com.messengerviewer.instagram.InstagramArchivePart
import com.messengerviewer.instagram.readInstagramConversation
import com.messengerviewer.instagram.readInstagramPartPreview
import com.messengerviewer.instagram.readInstagramSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UnifiedInstagramTest {
    private val fixture = generateSequence(File(".").canonicalFile) { it.parentFile }
        .map { it.resolve("test-fixtures/instagram-import/export/your_instagram_activity/messages/inbox/synthetic_chat_001") }
        .first(File::isDirectory)
    private val source = UnifiedSource("ig", ChatPlatform.INSTAGRAM, "content://fixture", "Instagram 1",
        myName = "Fixture Owner")
    private fun parts() = (1..2).map { number ->
        InstagramArchivePart(number) { fixture.resolve("message_$number.json").bufferedReader() }
    }

    @Test fun summariesCombinePartsAndParticipantsForTheEditor() {
        val result = readInstagramSummary(parts(), "fallback", ::readInstagramPartPreview)
        val summary = checkNotNull(result.archive)
        val rows = checkNotNull(readInstagramConversation(parts()).archive).messages
        assertEquals(rows.first().effectiveTimestamp, summary.firstTimestamp)
        assertEquals(rows.last().effectiveTimestamp, summary.preview.timestamp)
        assertEquals(listOf("Fixture Owner", "Fixture Friend"), summary.participants)
        assertEquals(10, summary.preview.count)
    }

    @Test fun instagramMappingPreservesMediaAndUsesOnlyTheSelectedParticipantAsMe() {
        val archive = checkNotNull(readInstagramConversation(parts()).archive)
        val rows = buildUnifiedInstagramRows(archive.messages, source) { raw ->
            if (raw.endsWith("absent.jpg")) null else "content://fixture/${raw.substringAfterLast('/')}"
        }
        assertTrue(rows.all { it.platform == ChatPlatform.INSTAGRAM && it.sourceId == source.id })
        assertTrue(rows.all { it.isSent == (it.senderName == source.myName) })
        assertTrue(buildUnifiedInstagramRows(archive.messages, source.copy(myName = null)) { null }.none { it.isSent })
        assertEquals("Café déjà vu ☕", rows[3].textContent)
        assertEquals(listOf("❤️"), rows[3].reactions)
        assertTrue(rows[4].isUnsent)
        assertNull(rows[4].textContent)
        assertEquals("absent.jpg", rows[5].mediaFileName)
        assertNull(rows[5].mediaUri)
        assertEquals(UnifiedMediaType.AUDIO, rows[6].mediaType)
        assertEquals(UnifiedMediaType.VIDEO, rows[7].mediaType)
        assertTrue(rows[8].textContent.orEmpty().contains("/reel/"))
        assertEquals(UnifiedMediaType.IMAGE, rows[9].mediaType)
        assertEquals(rows.map { it.id },
            buildUnifiedInstagramRows(archive.messages, source.copy(label = "Instagram, old account", myName = null)) { null }
                .map { it.id })
    }

    @Test fun mixedTimelineFiltersInstagramAndUsesSourceLabelsForDividers() {
        val igRows = buildUnifiedInstagramRows(
            listOf(Message(timestampMs = 120, content = "fixture"), Message(timestampMs = 140, content = "fixture")),
            source
        ) { null }
        val wa = UnifiedSource("wa", ChatPlatform.WHATSAPP, "content://wa", "WhatsApp 1")
        val messenger = UnifiedSource("msg", ChatPlatform.MESSENGER, "content://msg", "Messenger 1")
        val oldAccount = source.copy(id = "ig2", label = "Instagram, old account")
        val rows = mergeUnifiedSources(listOf(
            listOf(igRows.first().copy(id = "wa-id", sourceId = wa.id, platform = wa.platform, timestamp = 110)), igRows,
            listOf(igRows.first().copy(id = "msg-id", sourceId = messenger.id, platform = messenger.platform, timestamp = 130)),
            listOf(igRows.last().copy(id = "old-ig", sourceId = oldAccount.id, timestamp = 150))
        ))
        val sources = listOf(wa, source, messenger, oldAccount)
        val all = buildUnifiedTimeline(rows, sources, false, "", UnifiedFilter.All)
        assertEquals(listOf(ChatPlatform.WHATSAPP, ChatPlatform.INSTAGRAM, ChatPlatform.MESSENGER,
            ChatPlatform.INSTAGRAM, ChatPlatform.INSTAGRAM), all.items.filterIsInstance<UnifiedChatItem.MessageItem>()
            .map { it.message.platform })
        assertTrue(all.items.filterIsInstance<UnifiedChatItem.SourceDivider>().any { it.label == "Switched to Instagram 1" })
        val instagram = buildUnifiedTimeline(rows, sources, false, "fixture", UnifiedFilter.Platform(ChatPlatform.INSTAGRAM))
        assertEquals(3, instagram.items.filterIsInstance<UnifiedChatItem.MessageItem>().size)
        val old = buildUnifiedTimeline(rows, sources, false, "", UnifiedFilter.Source(oldAccount.id))
        assertEquals("old-ig", old.items.filterIsInstance<UnifiedChatItem.MessageItem>().single().message.id)
        val legacy = rows.first { it.platform == ChatPlatform.MESSENGER }
        val sameTimeInstagram = igRows.first().copy(timestamp = legacy.timestamp)
        assertEquals(setOf(legacy.id), legacyUnifiedStars(listOf(legacy, sameTimeInstagram), setOf(legacy.timestamp)))
        assertFalse(rows.any { it.isUnsent })
    }
}
