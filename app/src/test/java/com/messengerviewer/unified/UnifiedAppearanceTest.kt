package com.messengerviewer.unified

import com.messengerviewer.ChatStylePreference
import org.junit.Assert.assertEquals
import org.junit.Test

class UnifiedAppearanceTest {
    private fun message(platform: ChatPlatform, time: Long) = UnifiedMessage(
        id = "$platform-$time", sourceId = platform.name, platform = platform, timestamp = time,
        senderName = "Synthetic sender", isSent = false, textContent = "x",
        mediaType = UnifiedMediaType.NONE, mediaFileName = null, mediaUri = null
    )

    private fun messages(vararg counts: Pair<ChatPlatform, Int>): List<UnifiedMessage> {
        var time = 0L
        return counts.flatMap { (platform, count) -> List(count) { message(platform, ++time) } }
    }

    @Test fun autoUsesThePlatformWithTheMostMessages() {
        val rows = messages(ChatPlatform.MESSENGER to 5, ChatPlatform.INSTAGRAM to 2)
        assertEquals(ChatPlatform.MESSENGER, ChatStylePreference.AUTO.unifiedPlatform(emptyList(), rows))
    }

    @Test fun aTieGoesToTheNewestMessagesPlatform() {
        val rows = messages(ChatPlatform.WHATSAPP to 3, ChatPlatform.INSTAGRAM to 3)
        assertEquals(ChatPlatform.INSTAGRAM, ChatStylePreference.AUTO.unifiedPlatform(emptyList(), rows))
    }

    @Test fun aChosenStyleWinsOverTheMessages() {
        val rows = messages(ChatPlatform.MESSENGER to 9)
        assertEquals(ChatPlatform.WHATSAPP, ChatStylePreference.WHATSAPP.unifiedPlatform(emptyList(), rows))
    }
}
