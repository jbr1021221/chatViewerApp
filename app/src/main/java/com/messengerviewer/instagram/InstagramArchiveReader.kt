package com.messengerviewer.instagram

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.messengerviewer.ArchivePreview
import com.messengerviewer.MediaItem
import com.messengerviewer.Message
import com.messengerviewer.Reaction
import com.messengerviewer.unified.decodeMetaMessage
import com.messengerviewer.unified.readMetaArchive
import com.messengerviewer.unified.readMetaMessageObject
import java.io.IOException
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.concurrent.CancellationException

internal data class InstagramArchivePart(val number: Int, val open: () -> Reader?)
internal data class InstagramArchiveResult<T : Any>(val archive: T?, val unreadableParts: List<Int>)
internal data class InstagramConversation(
    val title: String?,
    val participants: List<String>,
    val messages: List<Message>,
    val rawMessages: List<Message>,
    val hiddenReactionNotices: Int,
    val keptReactionNotices: Int
)

data class InstagramPreviewRow(
    val order: Int,
    val timestamp: Long,
    val text: String,
    val sender: String,
    val kind: InstagramPreviewKind,
    val creator: String?
)
internal data class InstagramNoticePreview(val key: InstagramReactionKey, val row: InstagramPreviewRow)

internal data class InstagramPartPreview(
    val title: String?,
    val declaredParticipants: List<String>,
    val participants: List<String>,
    val count: Int,
    val latest: InstagramPreviewRow?,
    val firstTimestamp: Long?,
    val notices: List<InstagramNoticePreview>,
    val reactions: Map<InstagramReactionKey, Int>
)

internal data class InstagramSummary(
    val preview: ArchivePreview,
    val participants: List<String>,
    val firstTimestamp: Long?,
    val hiddenReactionNotices: Int,
    val keptReactionNotices: Int,
    val latest: InstagramPreviewRow?
)

internal data class InstagramPrefix(val title: String?, val participants: List<String>, val latest: InstagramPreviewRow?)

private val partName = Regex("""message_([1-9][0-9]*)\.json""")
internal fun instagramPartNumber(name: String): Int? = partName.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()

internal fun readInstagramConversation(
    parts: List<InstagramArchivePart>,
    checkActive: () -> Unit = {}
): InstagramArchiveResult<InstagramConversation> {
    var title: String? = null
    val participants = linkedSetOf<String>()
    val raw = mutableListOf<Message>()
    val unreadable = mutableListOf<Int>()
    for (part in parts.sortedBy { it.number }) {
        checkActive()
        val start = raw.size
        val metadata = readInstagramPart(part, checkActive, onMessage = raw::add)
        if (metadata == null) {
            raw.subList(start, raw.size).clear()
            unreadable.add(part.number)
        } else {
            if (title == null) title = metadata.title
            participants.addAll(metadata.participants)
        }
    }
    if (unreadable.size == parts.size) return InstagramArchiveResult(null, unreadable)

    val reactions = mutableMapOf<InstagramReactionKey, Int>()
    for (message in raw) {
        checkActive()
        message.addInstagramReactions(reactions)
    }
    // Use part and record order so the exact summary hides the same notices as the timeline.
    val hidden = mutableSetOf<Int>()
    var kept = 0
    raw.forEachIndexed { index, message ->
        checkActive()
        val notice = message.instagramReactionNotice() ?: return@forEachIndexed
        if (reactions.matchNotice(notice)) hidden.add(index) else kept++
    }
    val visible = if (hidden.isEmpty()) raw else raw.filterIndexed { index, _ -> index !in hidden }
    val timeline = visible.sortedBy { it.effectiveTimestamp }
    return InstagramArchiveResult(
        InstagramConversation(title, participants.toList(), timeline, raw, hidden.size, kept), unreadable
    )
}

internal fun readInstagramPreview(
    parts: List<InstagramArchivePart>,
    fallback: String,
    summarize: (InstagramArchivePart) -> InstagramPartPreview? = { readInstagramPartPreview(it) }
): InstagramArchiveResult<ArchivePreview> {
    val result = readInstagramSummary(parts, fallback, summarize)
    return InstagramArchiveResult(result.archive?.preview, result.unreadableParts)
}

internal fun readInstagramSummary(
    parts: List<InstagramArchivePart>,
    fallback: String,
    summarize: (InstagramArchivePart) -> InstagramPartPreview?
): InstagramArchiveResult<InstagramSummary> {
    val unreadable = mutableListOf<Int>()
    val summaries = parts.sortedBy { it.number }.mapNotNull { part ->
        summarize(part).also { if (it == null) unreadable.add(part.number) }
    }
    if (summaries.isEmpty()) return InstagramArchiveResult(null, unreadable)

    val title = summaries.firstNotNullOfOrNull { it.title } ?: fallback
    val participants = summaries.flatMap { it.participants }.distinct()
    val initial = (participants.firstOrNull() ?: title).firstOrNull()?.toString() ?: "?"
    val reactions = mutableMapOf<InstagramReactionKey, Int>()
    summaries.forEach { part ->
        part.reactions.forEach { (key, count) -> reactions[key] = (reactions[key] ?: 0) + count }
    }
    var hidden = 0
    var kept = 0
    var first = summaries.mapNotNull { it.firstTimestamp }.minOrNull()
    var latest: InstagramPreviewRow? = null
    for (part in summaries) {
        var latestInPart = part.latest
        for (notice in part.notices) {
            if (reactions.matchNotice(notice.key)) {
                hidden++
            } else {
                kept++
                val row = notice.row
                if (row.timestamp > 0) first = minOf(first ?: row.timestamp, row.timestamp)
                if (row.isNewerThan(latestInPart)) latestInPart = row
            }
        }
        if (latestInPart != null && (latest == null || latestInPart.timestamp > latest.timestamp)) latest = latestInPart
    }
    val preview = ArchivePreview(title, initial, summaries.sumOf { it.count } - hidden,
        latest?.text ?: "...", latest?.timestamp ?: 0L)
    return InstagramArchiveResult(InstagramSummary(preview, participants, first, hidden, kept, latest), unreadable)
}

internal fun readInstagramPartPreview(part: InstagramArchivePart, checkActive: () -> Unit = {}): InstagramPartPreview? {
    var count = 0
    var latest: InstagramPreviewRow? = null
    var first: Long? = null
    val senders = linkedSetOf<String>()
    val notices = mutableListOf<InstagramNoticePreview>()
    val reactions = mutableMapOf<InstagramReactionKey, Int>()
    val metadata = readInstagramPart(part, checkActive) { message ->
        val time = message.effectiveTimestamp
        message.effectiveSenderName.takeIf(String::isNotBlank)?.let(senders::add)
        message.addInstagramReactions(reactions)
        val notice = message.instagramReactionNotice()
        if (notice == null) {
            if (time > 0) first = minOf(first ?: time, time)
            if (latest?.timestamp?.let { time > it } != false) latest = message.previewRow(count)
        } else {
            notices.add(InstagramNoticePreview(notice, message.previewRow(count)))
        }
        count++
    } ?: return null
    return InstagramPartPreview(metadata.title, metadata.participants, (metadata.participants + senders).distinct(),
        count, latest, first, notices, reactions)
}

internal fun readInstagramPrefix(part: InstagramArchivePart, checkActive: () -> Unit = {}): InstagramPrefix? {
    var latest: InstagramPreviewRow? = null
    var order = 0
    val metadata = readInstagramPart(part, checkActive, messageLimit = 8) { message ->
        if (message.instagramReactionNotice() == null &&
            latest?.timestamp?.let { message.effectiveTimestamp > it } != false) latest = message.previewRow(order)
        order++
    } ?: return null
    return InstagramPrefix(metadata.title, metadata.participants, latest)
}

private fun InstagramPreviewRow.isNewerThan(other: InstagramPreviewRow?): Boolean =
    other == null || timestamp > other.timestamp || (timestamp == other.timestamp && order < other.order)

private fun Message.previewRow(order: Int) = InstagramPreviewRow(order, effectiveTimestamp, when {
    isUnsent -> "Message unsent"
    !textContent.isNullOrBlank() -> textContent.orEmpty().take(80)
    getAllMediaItems().isNotEmpty() -> "📎 Media"
    callDurationSeconds == 0L -> "Missed call"
    callDurationSeconds != null -> "Call"
    else -> "..."
}, effectiveSenderName, instagramPreviewKind(), shareOwner)

private data class InstagramPartMetadata(val title: String?, val participants: List<String>)

private fun readInstagramPart(
    part: InstagramArchivePart,
    checkActive: () -> Unit = {},
    messageLimit: Int? = null,
    onMessage: (Message) -> Unit
): InstagramPartMetadata? = try {
    part.open()?.use { reader ->
        var title: String? = null
        val participants = linkedSetOf<String>()
        readMetaArchive(
            reader,
            lenient = false,
            onParticipants = { names -> participants.addAll(names.map(::repairInstagramText).filter { it.isNotBlank() }) },
            onTitle = { title = repairInstagramText(it).takeIf(String::isNotBlank) },
            readMessage = { json ->
                checkActive()
                normalizeInstagramMessage(readMetaMessageObject(json).asJsonObject)
            },
            requireMessages = true,
            messageLimit = messageLimit,
            onMessage = onMessage
        )
        InstagramPartMetadata(title, participants.toList())
    }
} catch (error: Exception) {
    // Parsing errors can include source text. The caller receives only the part number.
    when (error) {
        is CancellationException -> throw error
        is IOException, is JsonParseException, is IllegalStateException,
        is NumberFormatException, is SecurityException, is UnsupportedOperationException -> null
        else -> throw error
    }
}

private fun normalizeInstagramMessage(fields: JsonObject): Message {
    if (fields.boolean("is_unsent") || fields.boolean("isUnsent")) {
        // The unsent marker takes precedence over stale content and attachments.
        return Message(
            senderName = repairInstagramText(fields.string("sender_name").orEmpty()),
            senderNameCamel = repairInstagramText(fields.string("senderName").orEmpty()),
            timestampMs = fields.string("timestamp_ms")?.toLongOrNull() ?: 0L,
            timestamp = fields.string("timestamp")?.toLongOrNull() ?: 0L,
            isUnsent = true
        )
    }
    val message = decodeMetaMessage(fields)
    val share = fields.get("share")?.takeIf { it.isJsonObject }?.asJsonObject
    val rawShareLink = share?.string("link")
    val shareKind = rawShareLink?.let(::instagramShareKind)
    val shareLink = rawShareLink.takeIf { shareKind != null }
    val content = (message.content ?: message.text)?.let(::repairInstagramText)
    val shareText = share?.string("share_text")?.let(::repairInstagramText)
    val shareOwner = share?.string("original_content_owner")?.let(::repairInstagramText)
    val archivedContent = if (share == null) content else {
        val captions = listOfNotNull(content, shareText).filter(String::isNotBlank).distinct()
        val link = shareLink?.takeUnless { url -> captions.any { url in it } }
        (captions + listOfNotNull(link)).joinToString("\n").ifBlank { "Shared item" }
    }
    val reactions: List<Reaction?>? = message.reactions
    val normalized = message.copy(
        senderName = repairInstagramText(fields.string("sender_name").orEmpty()),
        senderNameCamel = repairInstagramText(fields.string("senderName").orEmpty()),
        content = archivedContent,
        text = null,
        type = if (shareLink != null) "link" else fields.string("type") ?: "Generic",
        media = message.media.validMedia(),
        photos = message.photos.validMedia(),
        videos = message.videos.validMedia(),
        audioFiles = message.audioFiles.validMedia(),
        audioFilesCamel = message.audioFilesCamel.validMedia(),
        files = message.files.validMedia(),
        gifs = message.gifs.validMedia(),
        sticker = message.sticker.validMedia(),
        reactions = reactions?.mapNotNull { reaction ->
            reaction?.let {
                it.copy(reaction = repairInstagramText(it.reaction.orEmpty()), actor = repairInstagramText(it.actor.orEmpty()))
            }?.takeIf { it.reaction.isNotBlank() }
        },
        repliedTo = message.repliedTo?.let {
            it.copy(content = it.content?.let(::repairInstagramText), senderName = it.senderName?.let(::repairInstagramText))
        },
        shareLink = shareLink,
        shareText = shareText,
        shareOwner = shareOwner,
        shareKind = shareKind,
        callDurationSeconds = fields.string("call_duration")?.toLongOrNull()?.takeIf { it >= 0 }
    )
    return if (share == null && normalized.isInstagramOmittedAttachment())
        normalized.copy(isAttachmentOmitted = true)
    else normalized
}

private fun List<MediaItem?>?.validMedia(): List<MediaItem>? = this?.mapNotNull { it.validMedia() }

private fun MediaItem?.validMedia(): MediaItem? = this?.copy(
    uri = uri.orEmpty(),
    thumbnail = thumbnail?.takeIf { !it.uri.isNullOrBlank() }
)?.takeIf { it.effectiveUri.isNotBlank() }

private fun JsonObject.string(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString

private fun JsonObject.boolean(name: String): Boolean =
    get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean == true

// Repair complete byte sequences independently so valid Unicode can coexist with mojibake.
private val encodedUtf8 = Regex(
    "[\u00C2-\u00DF][\u0080-\u00BF]|[\u00E0-\u00EF][\u0080-\u00BF]{2}|[\u00F0-\u00F4][\u0080-\u00BF]{3}"
)

internal fun repairInstagramText(text: String): String = encodedUtf8.replace(text) { match ->
    try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(match.value.toByteArray(Charsets.ISO_8859_1))).toString()
    } catch (_: CharacterCodingException) {
        match.value
    }
}
