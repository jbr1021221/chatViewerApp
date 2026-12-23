package com.messengerviewer.library

import com.messengerviewer.unified.ChatPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRulesTest {
    @Test fun detectsEachKindOfDownload() {
        assertEquals(LibraryKind.INSTAGRAM_JSON, LibraryRules.detect(listOf(
            "your_instagram_activity/messages/inbox/friend_1/message_1.json"), "instagram-x"))
        assertEquals(LibraryKind.FACEBOOK_JSON, LibraryRules.detect(listOf(
            "your_facebook_activity/messages/inbox/friend_1/message_1.json",
            "your_facebook_activity/messages/inbox/friend_1/photos/a.jpg"), "facebook-x"))
        assertEquals(LibraryKind.META_HTML, LibraryRules.detect(listOf(
            "your_facebook_activity/messages/inbox/friend_1/message_1.html"), "facebook-x"))
        assertEquals(LibraryKind.WHATSAPP, LibraryRules.detect(listOf(
            "WhatsApp Chat with Friend.txt", "IMG-1.jpg", "PTT-1.opus"), "WhatsApp Chat with Friend"))
        assertEquals(LibraryKind.MESSENGER_JSON, LibraryRules.detect(listOf(
            "friend_1.json", "media/a.jpg"), "messages"))
        assertEquals(LibraryKind.UNKNOWN, LibraryRules.detect(listOf("a.jpg"), "photos"))
    }

    @Test fun instagramIsRecognisedByNameWhenTheFolderIsMissing() {
        assertEquals(LibraryKind.INSTAGRAM_JSON, LibraryRules.detect(listOf(
            "messages/inbox/friend_1/message_1.json"), "instagram-account-2025"))
    }

    @Test fun metaChatsListEachConversationFolderOnceWithItsSection() {
        val files = listOf(
            "a/messages/inbox/friend_1/message_1.json",
            "a/messages/inbox/friend_1/message_2.json",
            "a/messages/message_requests/other_2/message_1.json",
            "a/messages/inbox/friend_1/photos/x.jpg"
        )
        assertEquals(listOf("a/messages/inbox/friend_1" to "inbox", "a/messages/message_requests/other_2" to "message_requests"),
            LibraryRules.metaChats(files))
    }

    @Test fun summarizesAMessengerChatInOnePass() {
        val json = """
            {"participants": [{"name": "Me"}, "Friend"], "threadName": "Friend",
             "messages": [
               {"senderName": "Friend", "timestamp": 1700000000000, "text": "hi"},
               {"sender_name": "Me", "timestamp_ms": 1700000100000, "content": "hello"},
               {"senderName": "Third", "timestamp": 1690000000}
             ]}
        """.trimIndent()
        val summary = LibraryRules.summarizeMessenger(json.reader())
        assertEquals("Friend", summary.title)
        assertEquals(listOf("Me", "Friend", "Third"), summary.participants)
        assertEquals(3, summary.count)
        assertEquals(1690000000000L, summary.first)
        assertEquals(1700000100000L, summary.last)
    }

    @Test fun messengerTitleFallsBackToPeopleThenFileName() {
        val noTitle = LibraryRules.MessengerSummary(null, listOf("Me", "Friend"), 1, 0, 0)
        assertEquals("Friend", LibraryRules.messengerTitle(noTitle, "x.json", "Me"))
        val nobody = LibraryRules.MessengerSummary(null, emptyList(), 0, 0, 0)
        assertEquals("best friend", LibraryRules.messengerTitle(nobody, "best_friend_123.json", null))
    }

    @Test fun whatsappOwnerIsTheOtherPersonWhenEveryChatAgrees() {
        assertEquals("Me", LibraryRules.whatsappOwner(listOf("Friend" to listOf("Friend", "Me"))))
        assertEquals("Me", LibraryRules.whatsappOwner(listOf("A" to listOf("A", "Me"), "B" to listOf("Me", "B"))))
        assertNull(LibraryRules.whatsappOwner(listOf("A" to listOf("A", "Me"), "B" to listOf("Other", "B"))))
        assertNull(LibraryRules.whatsappOwner(listOf("Group" to listOf("A", "B", "Me"))))
    }

    @Test fun searchNeedsEveryWordInTheTitleOrPeople() {
        val chat = LibraryChat("id", ChatPlatform.MESSENGER, "Rahim Uddin", listOf("Rahim Uddin", "Me"), 1, 0, 0, "u", null)
        assertTrue(LibraryRules.matches(chat, "rahim"))
        assertTrue(LibraryRules.matches(chat, "  uddin  rahim "))
        assertTrue(LibraryRules.matches(chat, ""))
        assertFalse(LibraryRules.matches(chat, "rahim karim"))
    }

    @Test fun pickerHidesEmptyChatsAndDuplicateImports() {
        fun chat(id: String, title: String, count: Int, last: Long) =
            PickedChat(LibraryChat(id, ChatPlatform.MESSENGER, title, listOf(title, "Me"), count, 1, last, "$id/$title", null), "Me", id)
        val picked = LibraryRules.forPicker(listOf(
            chat("first", "A", 10, 100), chat("first", "Empty", 0, 0), chat("first", "B", 5, 300),
            chat("second", "A", 10, 100), chat("second", "B", 5, 300), chat("second", "C", 2, 200)
        ))
        assertEquals(listOf("B" to "first", "C" to "second", "A" to "first"), picked.map { it.chat.title to it.chat.importId })
    }
}
