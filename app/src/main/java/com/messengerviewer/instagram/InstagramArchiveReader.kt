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
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.concurrent.CancellationException

internal data class InstagramArchivePart(val number: Int, val open: () -> Reader?)
internal data class InstagramArchiveResult<T : Any>(val archive: T?, val unreadableParts: List<Int>)
internal data class InstagramConversation(
    val title: String?,
    val participants: List<String>,
    val messages: List<Message>
)

internal data class InstagramPartPreview(
    val title: String?,
    val participants: List<String>,
    val count: Int,
    val text: String,
    val timestamp: Long,
    val firstTimestamp: Long?
)

internal data class InstagramSummary(
    val preview: ArchivePreview,
    val participants: List<String>,
    val firstTimestamp: Long?
)

private val partName = Regex("""message_([1-9][0-9]*)\.json""")
internal fun instagramPartNumber(name: String): Int? = partName.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()

internal fun readInstagramConversation(
    parts: List<InstagramArchivePart>,
    checkActive: () -> Unit = {}
): InstagramArchiveResult<InstagramConversation> {
    var title: String? = null
    val participants = linkedSetOf<String>()
    val timeline = mutableListOf<Message>()
    val unreadable = mutableListOf<Int>()
    for (part in parts.sortedBy { it.number }) {
        checkActive()
        val start = timeline.size
        val metadata = readInstagramPart(part, checkActive, timeline::add)
        if (metadata == null) {
            timeline.subList(start, timeline.size).clear()
            unreadable.add(part.number)
        } else {
            if (title == null) title = metadata.title
            participants.addAll(metadata.participants)
        }
    }
    if (unreadable.size == parts.size) return InstagramArchiveResult(null, unreadable)
    timeline.sortBy { it.effectiveTimestamp }
    return InstagramArchiveResult(InstagramConversation(title, participants.toList(), timeline), unreadable)
}

internal fun readInstagramPreview(
    parts: List<InstagramArchivePart>,
    fallback: String,
    summarize: (InstagramArchivePart) -> InstagramPartPreview? = ::readInstagramPartPreview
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
    val latest = summaries.filter { it.count > 0 }.maxByOrNull { it.timestamp }
    val preview = ArchivePreview(title, initial, summaries.sumOf { it.count }, latest?.text ?: "...", latest?.timestamp ?: 0L)
    val first = summaries.mapNotNull { it.firstTimestamp }.minOrNull()
    return InstagramArchiveResult(InstagramSummary(preview, participants, first), unreadable)
}

internal fun readInstagramPartPreview(part: InstagramArchivePart): InstagramPartPreview? {
    var count = 0
    var timestamp = 0L
    var text = "..."
    var first: Long? = null
    val senders = linkedSetOf<String>()
    val metadata = readInstagramPart(part) { message ->
        val time = message.effectiveTimestamp
        if (time > 0) first = minOf(first ?: time, time)
        message.effectiveSenderName.takeIf(String::isNotBlank)?.let(senders::add)
        if (count == 0 || message.effectiveTimestamp > timestamp) {
            timestamp = message.effectiveTimestamp
            text = when {
                message.isUnsent -> "Message unsent"
                !message.textContent.isNullOrBlank() -> message.textContent.orEmpty().take(80)
                message.getAllMediaItems().isNotEmpty() -> "📎 Media"
                else -> "..."
            }
        }
        count++
    } ?: return null
    return InstagramPartPreview(metadata.title, (metadata.participants + senders).distinct(), count, text, timestamp, first)
}

private data class InstagramPartMetadata(val title: String?, val participants: List<String>)

private fun readInstagramPart(
    part: InstagramArchivePart,
    checkActive: () -> Unit = {},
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
        // An explicit unsent marker takes precedence over any stale content or attachments.
        return Message(
            senderName = repairInstagramText(fields.string("sender_name").orEmpty()),
            timestampMs = fields.string("timestamp_ms")?.toLongOrNull() ?: 0L,
            isUnsent = true
        )
    }
    val message = decodeMetaMessage(fields)
    val share = fields.get("share")?.takeIf { it.isJsonObject }?.asJsonObject
    val shareLink = share?.string("link")?.takeIf(::isArchivedWebLink)
    val content = (message.content ?: message.text)?.let(::repairInstagramText)
    val shareText = share?.string("share_text")?.let(::repairInstagramText)
    val archivedContent = if (share == null) content else {
        val captions = listOfNotNull(content, shareText).filter(String::isNotBlank).distinct()
        val link = shareLink?.takeUnless { url -> captions.any { url in it } }
        (captions + listOfNotNull(link)).joinToString("\n").ifBlank { "Shared item" }
    }
    val reactions: List<Reaction?>? = message.reactions
    return message.copy(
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
        }
    )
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

private fun isArchivedWebLink(link: String): Boolean = runCatching {
    val uri = URI(link)
    (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) && !uri.host.isNullOrBlank()
}.getOrDefault(false)

// Repair each complete byte sequence independently so correctly encoded text can coexist with mojibake.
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
