package com.messengerviewer.instagram

import com.messengerviewer.Message
import java.net.URI
import java.net.URISyntaxException

enum class InstagramShareKind { REEL, POST, STORY, GIF, OTHER }

internal fun instagramShareKind(link: String): InstagramShareKind? {
    val uri = try {
        URI(link)
    } catch (_: URISyntaxException) {
        return null
    }
    if (!uri.scheme.equals("https", ignoreCase = true) && !uri.scheme.equals("http", ignoreCase = true)) return null
    val host = uri.host?.lowercase()?.trimEnd('.')?.takeIf(String::isNotEmpty) ?: return null
    val path = uri.path.orEmpty().trimStart('/').substringBefore('/')
    return when {
        host == "instagram.com" || host.endsWith(".instagram.com") -> when (path) {
            "reel", "reels" -> InstagramShareKind.REEL
            "p", "tv" -> InstagramShareKind.POST
            "stories" -> InstagramShareKind.STORY
            else -> InstagramShareKind.OTHER
        }
        (host == "facebook.com" || host.endsWith(".facebook.com")) &&
            (path == "reel" || path == "reels") -> InstagramShareKind.REEL
        host == "giphy.com" || host.endsWith(".giphy.com") -> InstagramShareKind.GIF
        else -> InstagramShareKind.OTHER
    }
}

internal data class InstagramReactionKey(val actor: String, val emoji: String)
private val reacted = Regex("""^(?:(.+) )?reacted (\S+) to your message\.?$""", RegexOption.IGNORE_CASE)
private val liked = Regex("""^(?:(.+) )?liked a message\.?$""", RegexOption.IGNORE_CASE)

internal fun Message.instagramReactionNotice(): InstagramReactionKey? {
    if (isUnsent || shareLink != null || callDurationSeconds != null) return null
    val text = textContent?.trim() ?: return null
    val match = reacted.matchEntire(text)
    val notice = match ?: liked.matchEntire(text) ?: return null
    val sender = effectiveSenderName.trim()
    val writtenActor = notice.groupValues[1].trim()
    if (sender.isEmpty() || (writtenActor.isNotEmpty() && writtenActor != sender) ||
        getAllMediaItems().isNotEmpty()) return null
    val emoji = match?.groupValues?.get(2) ?: "❤"
    return InstagramReactionKey(sender, emoji.reactionEmoji())
}

private val attachmentNotice = Regex("""^(?:@?[A-Za-z0-9_.]+ )?sent an attachment\.$""", RegexOption.IGNORE_CASE)

internal fun Message.isInstagramOmittedAttachment(): Boolean {
    val text = textContent?.trim() ?: return false
    val matchesNotice = attachmentNotice.matches(text) ||
        text.equals("$effectiveSenderName sent an attachment.", ignoreCase = true)
    return matchesNotice && getAllMediaItems().isEmpty()
}

internal fun Message.addInstagramReactions(counts: MutableMap<InstagramReactionKey, Int>) {
    reactions.orEmpty().forEach { reaction ->
        val actor = reaction.actor.trim()
        val emoji = reaction.reaction.reactionEmoji()
        if (actor.isNotEmpty() && emoji.isNotEmpty()) {
            val key = InstagramReactionKey(actor, emoji)
            counts[key] = (counts[key] ?: 0) + 1
        }
    }
}

internal fun MutableMap<InstagramReactionKey, Int>.matchNotice(key: InstagramReactionKey): Boolean {
    val available = this[key] ?: return false
    if (available == 1) remove(key) else this[key] = available - 1
    return true
}

private fun String.reactionEmoji() = trim().replace("\uFE0E", "").replace("\uFE0F", "")
