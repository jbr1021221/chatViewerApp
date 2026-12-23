package com.messengerviewer.unified

import android.content.Context
import android.net.Uri
import com.messengerviewer.Message
import com.messengerviewer.instagram.InstagramArchiveDocuments

internal fun readUnifiedInstagram(
    context: Context,
    source: UnifiedSource,
    checkActive: () -> Unit
): Pair<List<UnifiedMessage>, Boolean> {
    val documents = InstagramArchiveDocuments(context)
    val folder = Uri.parse(source.exportUri)
    val result = documents.read(documents.openThread(folder, source.label), checkActive)
    val archive = checkNotNull(result.archive) { "Instagram conversation could not be read" }
    val embedded by lazy { documents.mediaIndex(folder, checkActive) }
    val linked = listOfNotNull(source.mediaFolderUri, source.chatFolderUri).distinct()
        .map { folderUri -> lazy { documents.mediaIndex(Uri.parse(folderUri), checkActive) } }
    val rows = buildUnifiedInstagramRows(archive.messages, source, checkActive) { raw ->
        embedded.resolve(raw) {
            linked.firstNotNullOfOrNull { it.value.resolve(raw) }
        }?.toString()
    }
    return rows to result.unreadableParts.isNotEmpty()
}

internal fun buildUnifiedInstagramRows(
    messages: List<Message>,
    source: UnifiedSource,
    checkActive: () -> Unit = {},
    resolveMedia: (String) -> String?
): List<UnifiedMessage> {
    val ids = UnifiedMessageIds(source.id)
    val me = source.myName?.takeIf(String::isNotBlank)
    return messages.map { message ->
        checkActive()
        val sender = message.effectiveSenderName
        val time = message.effectiveTimestamp
        val text = message.textContent.takeUnless { message.isUnsent }
        val (type, raw) = if (message.isUnsent) UnifiedMediaType.NONE to null else message.instagramMedia()
        UnifiedMessage(
            id = ids.next(time.toString(), sender, text, raw, message.isUnsent),
            sourceId = source.id,
            platform = ChatPlatform.INSTAGRAM,
            timestamp = time,
            senderName = sender,
            isSent = me != null && sender.equals(me, ignoreCase = true),
            textContent = text,
            mediaType = type,
            mediaFileName = raw?.replace('\\', '/')?.substringAfterLast('/'),
            mediaUri = raw?.let(resolveMedia),
            reply = message.repliedTo.takeUnless { message.isUnsent },
            reactions = if (message.isUnsent) emptyList() else message.reactions.orEmpty().map { it.reaction },
            isUnsent = message.isUnsent,
            shareLink = message.shareLink,
            shareText = message.shareText,
            shareOwner = message.shareOwner,
            shareKind = message.shareKind,
            callDurationSeconds = message.callDurationSeconds,
            isAttachmentOmitted = message.isAttachmentOmitted
        )
    }
}

private fun Message.instagramMedia(): Pair<UnifiedMediaType, String?> {
    effectiveAudioFiles?.firstOrNull()?.let { return UnifiedMediaType.AUDIO to it.effectiveUri }
    effectiveAudio?.firstOrNull()?.let { return UnifiedMediaType.AUDIO to it.effectiveUri }
    val image = effectivePhotos?.firstOrNull() ?: gifs?.firstOrNull() ?: sticker
    if (image != null) return UnifiedMediaType.IMAGE to image.effectiveUri
    val video = effectiveVideos?.firstOrNull() ?: allMp4Items?.firstOrNull()
    if (video != null) return UnifiedMediaType.VIDEO to video.effectiveUri
    val attachment = files?.firstOrNull() ?: media?.firstOrNull()
    return if (attachment == null) UnifiedMediaType.NONE to null else UnifiedMediaType.FILE to attachment.effectiveUri
}
