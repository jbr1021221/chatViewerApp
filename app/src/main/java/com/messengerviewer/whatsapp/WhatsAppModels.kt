package com.messengerviewer.whatsapp

data class WhatsAppConversation(
    val participants: List<String>,
    val messages: List<WhatsAppMessage>,
    val exportFileName: String = ""
)

data class WhatsAppMessage(
    val timestamp: Long,           // epoch ms
    val senderName: String,        // "" for system messages
    val textContent: String?,
    val mediaFileName: String?,    // e.g. "PTT-20250615-WA0019.opus"
    val mediaType: WhatsAppMediaType,
    val isSystem: Boolean,
    val exportTimestamp: String? = null
)

enum class WhatsAppMediaType { NONE, IMAGE, VIDEO, AUDIO, DOCUMENT }

sealed class WhatsAppChatItem {
    data class DateHeader(val dateLabel: String) : WhatsAppChatItem()
    data class SystemMessage(val text: String) : WhatsAppChatItem()
    data class MessageItem(val message: WhatsAppMessage, val isSent: Boolean) : WhatsAppChatItem()
}

data class WhatsAppConversationSummary(
    val contactName: String,
    val ownerName: String = "",
    val contactInitial: String,
    val fileUri: android.net.Uri,
    val folderUri: android.net.Uri,
    val folderPath: String = "",
    val messageCount: Int,
    val lastMessage: String,
    val lastTimestamp: Long,
    val participantNames: List<String>
)
