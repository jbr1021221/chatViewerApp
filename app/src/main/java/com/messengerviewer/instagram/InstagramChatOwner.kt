package com.messengerviewer.instagram

import com.messengerviewer.Message

internal const val INSTAGRAM_CHAT_OWNERS = "instagram_chat_owners"

internal fun resolveInstagramChatOwner(participants: List<String>, saved: String?, inferred: String?): String? =
    sequenceOf(saved, inferred).filterNotNull().firstOrNull { it.isNotBlank() && it in participants }

/** The reader provides the visible timeline in chronological order. */
internal fun instagramLatestByParticipant(participants: List<String>, messages: List<Message>): Map<String, Message> {
    val remaining = participants.toMutableSet()
    val latest = mutableMapOf<String, Message>()
    for (message in messages.asReversed()) {
        if (remaining.isEmpty()) break
        val sender = message.effectiveSenderName
        if (remaining.remove(sender)) latest[sender] = message
    }
    return latest
}
