package com.messengerviewer.instagram

import com.messengerviewer.Message

internal class InstagramSharedMedia(messages: List<Message>) {
    val shares = messages.filter { message ->
        message.shareLink != null && message.shareKind in filters
    }
    val reels = count(InstagramShareKind.REEL)
    val images = messages.sumOf { it.photos.orEmpty().size }
    val videos = messages.sumOf { it.videos.orEmpty().size }
    val audio = messages.sumOf { it.effectiveAudioFiles.orEmpty().size }

    fun count(kind: InstagramShareKind?): Int =
        if (kind == null) shares.size else shares.count { it.shareKind == kind }

    fun pages(kind: InstagramShareKind?, newestFirst: Boolean): List<Message> {
        val selected = if (kind == null) shares else shares.filter { it.shareKind == kind }
        return if (newestFirst) selected.asReversed() else selected
    }

    companion object {
        val filters = listOf(InstagramShareKind.REEL, InstagramShareKind.POST, InstagramShareKind.STORY)
    }
}
