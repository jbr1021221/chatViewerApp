package com.messengerviewer.unified

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedTimelineTest {
    private val a = UnifiedSource("a", ChatPlatform.MESSENGER, "a.json", "Messenger, old account")
    private val b = UnifiedSource("b", ChatPlatform.MESSENGER, "b.json", "Messenger 2")
    private val wa = UnifiedSource("wa", ChatPlatform.WHATSAPP, "wa.txt", "WhatsApp 1")
    private val sources = listOf(a, b, wa)

    @Test
    fun chronologicalMergeUsesSourceOrderThenExportOrderForEqualTimestamps() {
        val firstSource = listOf(message(a, "a1", 2000), message(a, "a2", 2000))
        val secondSource = listOf(message(b, "b1", 1000), message(b, "b2", 2000))
        val thirdSource = listOf(message(wa, "w1", 3000))
        assertEquals(listOf("b1", "a1", "a2", "b2", "w1"),
            mergeUnifiedSources(listOf(firstSource, secondSource, thirdSource)).map { it.id })
    }

    @Test
    fun deduplicationPairsOccurrencesAndKeepsOtherPlatformsAndMedia() {
        val first = listOf(message(a, "a1"), message(a, "a2"))
        val second = listOf(message(b, "b1"), message(b, "b2"), message(b, "b3"),
            message(b, "attachment").copy(textContent = null, mediaType = UnifiedMediaType.FILE))
        val rows = mergeUnifiedSources(listOf(first, second, listOf(message(wa, "w1"))))
        val original = buildUnifiedTimeline(rows, sources, false, "", UnifiedFilter.All)
        assertEquals(7, original.ids().size)
        val deduped = buildUnifiedTimeline(rows, sources, true, "", UnifiedFilter.All)
        assertEquals(listOf("a1", "a2", "b3", "attachment", "w1"), deduped.ids())
        assertEquals(mapOf("b1" to "a1", "b2" to "a2"), deduped.aliases)
        assertEquals(listOf("Switched to Messenger 2", "Switched to WhatsApp 1"),
            deduped.items.filterIsInstance<UnifiedChatItem.SourceDivider>().map { it.label })
    }

    @Test
    fun searchIsConstrainedBySourcePlatformOrAll() {
        val rows = mergeUnifiedSources(listOf(listOf(message(a, "a1")), listOf(message(b, "b1")),
            listOf(message(wa, "w1").copy(textContent = "something else"))))
        assertEquals(listOf("a1", "b1"), buildUnifiedTimeline(rows, sources, false, "NEEDLE",
            UnifiedFilter.Platform(ChatPlatform.MESSENGER)).ids())
        assertEquals(listOf("b1"), buildUnifiedTimeline(rows, sources, false, "needle",
            UnifiedFilter.Source(b.id)).ids())
        assertTrue(buildUnifiedTimeline(rows, sources, false, "needle",
            UnifiedFilter.Platform(ChatPlatform.WHATSAPP)).ids().isEmpty())
    }

    @Test
    fun legacyStarsExcludeAmbiguousTimestampsAndNeverIncludeWhatsAppRows() {
        val rows = listOf(message(a, "a1", 1000), message(a, "a2", 1000), message(a, "a3", 2000),
            message(b, "b1", 2000), message(wa, "w1", 3000))
        assertEquals(setOf("a1", "a2"), legacyUnifiedStars(rows, setOf(1000L, 2000L, 3000L)))
    }

    @Test
    fun messageIdentitySurvivesReloadAndDistinguishesIdenticalOccurrences() {
        val first = UnifiedMessageIds(a.id)
        val again = UnifiedMessageIds(a.id)
        val other = UnifiedMessageIds(b.id)
        val id = first.next("1", "Sender", "needle", null)
        assertEquals(id, again.next("1", "Sender", "needle", null))
        assertNotEquals(id, first.next("1", "Sender", "needle", null))
        assertNotEquals(id, other.next("1", "Sender", "needle", null))
    }

    private fun UnifiedTimeline.ids() = items.filterIsInstance<UnifiedChatItem.MessageItem>().map { it.message.id }

    private fun message(source: UnifiedSource, id: String, time: Long = 2000) = UnifiedMessage(
        id = id,
        sourceId = source.id,
        platform = source.platform,
        timestamp = time,
        senderName = "Synthetic sender",
        isSent = false,
        textContent = "needle",
        mediaType = UnifiedMediaType.NONE,
        mediaFileName = null,
        mediaUri = null
    )
}
