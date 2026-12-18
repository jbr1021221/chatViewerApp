package com.messengerviewer.unified

import java.util.UUID
import com.messengerviewer.ReplyTo

enum class ChatPlatform { WHATSAPP, MESSENGER, INSTAGRAM }

enum class UnifiedMediaType { NONE, IMAGE, VIDEO, AUDIO, FILE }

data class UnifiedMessage(
    val id: String = UUID.randomUUID().toString(),
    val platform: ChatPlatform,
    val timestamp: Long,
    val senderName: String,
    val isSent: Boolean,
    val textContent: String?,
    val mediaType: UnifiedMediaType,
    val mediaFileName: String?,
    val mediaUri: String?,
    val reply: ReplyTo? = null,
    val reactions: List<String> = emptyList(),
    val isUnsent: Boolean = false
)

data class PersonProfile(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val whatsappFileUri: String? = null,
    val whatsappFolderUri: String? = null,       // tree URI for media alongside chat
    val whatsappMediaFolderUri: String? = null,  // dedicated media folder (separate export)
    val messengerFileUri: String? = null,
    val messengerFolderUri: String? = null,      // tree URI for media alongside chat
    val messengerMediaFolderUri: String? = null, // dedicated media folder (separate export)
    val createdAt: Long = System.currentTimeMillis()
)

sealed class UnifiedChatItem {
    data class DateHeader(val dateLabel: String) : UnifiedChatItem()
    data class PlatformDivider(val label: String, val colorHex: String) : UnifiedChatItem()
    data class MessageItem(val message: UnifiedMessage) : UnifiedChatItem()
}
