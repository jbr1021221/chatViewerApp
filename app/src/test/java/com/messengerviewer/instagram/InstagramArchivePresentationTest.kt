package com.messengerviewer.instagram

import com.messengerviewer.ChatItem
import com.messengerviewer.Message
import com.messengerviewer.buildMessengerTimeline
import com.messengerviewer.unified.ChatPlatform
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstagramArchivePresentationTest {
    @Test fun usernamesUseOnlyThePublicPartOfTheFolder() {
        assertEquals("synthetic.person", instagramUsername("synthetic.person_123456789"))
        assertNull(instagramUsername("123456789"))
        assertNull(instagramUsername("archive folder"))
    }

    @Test fun separatorsUseDayChangesAndGapsStrictlyOverAnHour() {
        val messages = listOf(
            "2025-04-02T23:55:00Z", "2025-04-03T00:05:00Z", "2025-04-03T01:05:00Z", "2025-04-03T02:06:00Z"
        ).map { Message(timestampMs = Instant.parse(it).toEpochMilli()) }
        val today = LocalDate.of(2025, 4, 3)
        val rows = buildMessengerTimeline(messages, "", ChatPlatform.INSTAGRAM, "", emptySet(), ZoneOffset.UTC,
            Locale.US) { instagramArchiveDate(it, today, Locale.US, true, "Today", "Yesterday") }
        assertEquals(listOf("YESTERDAY 11:55 PM", "TODAY 12:05 AM", "TODAY 2:06 AM"),
            rows.filterIsInstance<ChatItem.DateHeader>().map { it.dateText })
        val otherStyle = buildMessengerTimeline(messages, "", ChatPlatform.INSTAGRAM, "", emptySet(), ZoneOffset.UTC, Locale.US)
        assertEquals(2, otherStyle.filterIsInstance<ChatItem.DateHeader>().size)
    }
}
