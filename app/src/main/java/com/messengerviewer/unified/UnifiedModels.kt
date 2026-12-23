package com.messengerviewer.unified

import java.util.UUID
import com.messengerviewer.ReplyTo
import com.messengerviewer.instagram.InstagramShareKind

enum class ChatPlatform { WHATSAPP, MESSENGER, INSTAGRAM }

enum class UnifiedMediaType { NONE, IMAGE, VIDEO, AUDIO, FILE }

data class UnifiedMessage(
    val id: String,
    val sourceId: String,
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
    val isUnsent: Boolean = false,
    val shareLink: String? = null,
    val shareText: String? = null,
    val shareOwner: String? = null,
    val shareKind: InstagramShareKind? = null,
    val callDurationSeconds: Long? = null,
    val isAttachmentOmitted: Boolean = false
)

data class UnifiedSource(
    val id: String,
    val platform: ChatPlatform,
    val exportUri: String,
    val label: String,
    val chatFolderUri: String? = null,
    val mediaFolderUri: String? = null,
    val myName: String? = null
)

/**
 * A chat stored as a Meta conversation folder (message_1.json…): every Instagram source, and
 * Facebook Messenger chats from "Download your information" in JSON.
 */
internal val UnifiedSource.isMetaThread: Boolean
    get() = platform == ChatPlatform.INSTAGRAM ||
        (platform == ChatPlatform.MESSENGER && exportUri.contains("/tree/"))

data class PersonProfile(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val whatsappFileUri: String? = null,
    val whatsappFolderUri: String? = null,       // tree URI for media alongside chat
    val whatsappMediaFolderUri: String? = null,  // dedicated media folder (separate export)
    val messengerFileUri: String? = null,
    val messengerFolderUri: String? = null,      // tree URI for media alongside chat
    val messengerMediaFolderUri: String? = null, // dedicated media folder (separate export)
    val createdAt: Long = System.currentTimeMillis(),
    val removeDuplicates: Boolean = false,
    val useDisplayNameForReceived: Boolean = false,
    // Old profiles have no source list until migrated.
    val sources: List<UnifiedSource>? = null
)

sealed class UnifiedChatItem {
    data class DateHeader(val dateLabel: String) : UnifiedChatItem()
    data class SourceDivider(val label: String, val nextMessageId: String) : UnifiedChatItem()
    data class MessageItem(val message: UnifiedMessage) : UnifiedChatItem()
}
