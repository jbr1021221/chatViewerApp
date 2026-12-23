package com.messengerviewer.instagram

import com.messengerviewer.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstagramChatOwnerTest {
    @Test fun validSavedChoiceWinsAndUnresolvedNeverFallsBackToFirstParticipant() {
        val participants = listOf("Synthetic Participant A", "Synthetic Participant B")
        assertNull(resolveInstagramChatOwner(participants, null, null))
        assertNull(resolveInstagramChatOwner(participants, "Unknown", "Unknown"))
        assertEquals(participants[1], resolveInstagramChatOwner(participants, null, participants[1]))
        assertEquals(participants[0], resolveInstagramChatOwner(participants, participants[0], participants[1]))
    }

    @Test fun optionsPreviewEachParticipantsLatestVisibleRecord() {
        val participants = listOf("Synthetic Participant A", "Synthetic Participant B", "Synthetic Participant C")
        val messages = listOf(
            Message(senderName = participants[0], timestampMs = 10, content = "Synthetic first"),
            Message(senderName = participants[1], timestampMs = 15, photos = emptyList()),
            Message(senderName = participants[0], timestampMs = 20, content = "Synthetic latest")
        )
        val latest = instagramLatestByParticipant(participants, messages)
        assertEquals(setOf(participants[0], participants[1]), latest.keys)
        assertEquals(20L, latest[participants[0]]?.effectiveTimestamp)
        assertEquals(15L, latest[participants[1]]?.effectiveTimestamp)
    }
}
