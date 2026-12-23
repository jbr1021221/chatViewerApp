package com.messengerviewer.instagram

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.StringReader

class InstagramNoticeVariantsTest {
    @Test fun noticesWithoutActorPrefixesUseSenderAndStillRequireMatchingReactions() {
        val part = InstagramArchivePart(1) { StringReader("""{"messages":[
            {"sender_name":"Synthetic Peer","timestamp_ms":3,"content":"Reacted 🔥 to your message"},
            {"sender_name":"Synthetic Peer","timestamp_ms":2,"content":"Liked a message"},
            {"sender_name":"Synthetic Peer","timestamp_ms":1,"content":"Reacted 👍 to your message"},
            {"sender_name":"Synthetic Account","timestamp_ms":9,"content":"Synthetic target",
                "reactions":[{"actor":"Synthetic Peer","reaction":"🔥"},{"actor":"Synthetic Peer","reaction":"❤️"}]}
        ]}""") }
        val messages = checkNotNull(readInstagramConversation(listOf(part)).archive)
        assertEquals(2, messages.hiddenReactionNotices)
        assertEquals(1, messages.keptReactionNotices)
        assertEquals(listOf(1L, 9L), messages.messages.map { it.effectiveTimestamp })
        assertEquals(4, messages.rawMessages.size)
    }
}
