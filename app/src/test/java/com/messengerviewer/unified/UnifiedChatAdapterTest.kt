package com.messengerviewer.unified

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnifiedChatAdapterTest {
    private val messenger = message(ChatPlatform.MESSENGER)
    private val whatsapp = message(ChatPlatform.WHATSAPP)
    private val date = UnifiedChatItem.DateHeader("June 1, 2025")
    private val divider = UnifiedChatItem.SourceDivider("Switched to WhatsApp", whatsapp.message.id)

    @Test
    fun messagesUseTheirOwnPlatform() {
        val rows = listOf(messenger, whatsapp)
        assertEquals(ChatPlatform.MESSENGER, UnifiedChatAdapter.platformAt(rows, 0))
        assertEquals(ChatPlatform.WHATSAPP, UnifiedChatAdapter.platformAt(rows, 1))
    }

    @Test
    fun dateAndDividerUseFollowingMessageEvenWithOtherDecorationsBetweenThem() {
        val rows = listOf(messenger, date, divider, whatsapp)
        assertEquals(ChatPlatform.WHATSAPP, UnifiedChatAdapter.platformAt(rows, 1))
        assertEquals(ChatPlatform.WHATSAPP, UnifiedChatAdapter.platformAt(rows, 2))
    }

    @Test
    fun trailingHeaderUsesLastMessagePlatform() {
        assertEquals(ChatPlatform.MESSENGER, UnifiedChatAdapter.platformAt(listOf(messenger, date), 1))
    }

    @Test
    fun emptyOrHeaderOnlyListHasNoPlatform() {
        assertNull(UnifiedChatAdapter.platformAt(emptyList(), 0))
        assertNull(UnifiedChatAdapter.platformAt(listOf(date), 0))
        assertNull(UnifiedChatAdapter.platformAt(listOf(messenger), -1))
        assertNull(UnifiedChatAdapter.platformAt(listOf(messenger), 1))
    }

    private fun message(platform: ChatPlatform) = UnifiedChatItem.MessageItem(
        UnifiedMessage(
            id = platform.name,
            sourceId = platform.name,
            platform = platform,
            timestamp = 1L,
            senderName = "Synthetic sender",
            isSent = false,
            textContent = "Synthetic message",
            mediaType = UnifiedMediaType.NONE,
            mediaFileName = null,
            mediaUri = null
        )
    )
}
