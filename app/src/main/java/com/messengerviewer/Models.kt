package com.messengerviewer

import com.google.gson.JsonArray
import com.google.gson.annotations.SerializedName
import com.messengerviewer.instagram.InstagramShareKind

data class Conversation(
    @SerializedName("participants") val participantsRaw: JsonArray? = null,
    @SerializedName("messages") val messages: List<Message> = emptyList(),
    @SerializedName("title") val title: String = "",
    @SerializedName("threadName") val threadName: String = "",
    @SerializedName("thread_type") val threadType: String = ""
) {
    val participants: List<Participant> get() {
        val array = participantsRaw ?: return emptyList()
        return array.mapNotNull { element ->
            when {
                element.isJsonObject ->
                    Participant(element.asJsonObject.get("name")?.asString ?: "")
                element.isJsonPrimitive ->
                    Participant(element.asString)
                else -> null
            }
        }
    }
}

data class Participant(val name: String = "")

data class Message(
    @SerializedName("sender_name") val senderName: String = "",
    @SerializedName("senderName") val senderNameCamel: String = "",
    @SerializedName("timestamp_ms") val timestampMs: Long = 0L,
    @SerializedName("timestamp") val timestamp: Long = 0L,
    @SerializedName("content") val content: String? = null,
    @SerializedName("text") val text: String? = null,
    @SerializedName("media") val media: List<MediaItem>? = null,
    @SerializedName("photos") val photos: List<MediaItem>? = null,
    @SerializedName("videos") val videos: List<MediaItem>? = null,
    @SerializedName("audio_files") val audioFiles: List<MediaItem>? = null,
    @SerializedName("audioFiles") val audioFilesCamel: List<MediaItem>? = null,
    @SerializedName("files") val files: List<MediaItem>? = null,
    @SerializedName("gifs") val gifs: List<MediaItem>? = null,
    @SerializedName("sticker") val sticker: MediaItem? = null,
    @SerializedName("reactions") val reactions: List<Reaction>? = null,
    @SerializedName("type") val type: String = "Generic",
    @SerializedName("isUnsent") val isUnsent: Boolean = false,
    @SerializedName("replied_to") val repliedTo: ReplyTo? = null,
    @Transient val shareLink: String? = null,
    @Transient val shareText: String? = null,
    @Transient val shareOwner: String? = null,
    @Transient val shareKind: InstagramShareKind? = null,
    @Transient val callDurationSeconds: Long? = null,
    @Transient val isAttachmentOmitted: Boolean = false
) {
    val effectiveSenderName: String get() = senderName.ifEmpty { senderNameCamel }
    val effectiveAudioFiles: List<MediaItem>? get() = audioFiles ?: audioFilesCamel

    // Photos: from "media" array filtered by image extension, or legacy "photos" field
    val effectivePhotos: List<MediaItem>? get() {
        val fromMedia = media?.filter { item ->
            val uri = item.effectiveUri.lowercase()
            uri.endsWith(".jpg") || uri.endsWith(".jpeg") ||
            uri.endsWith(".png") || uri.endsWith(".gif") || uri.endsWith(".webp")
        }
        return if (!fromMedia.isNullOrEmpty()) fromMedia else photos
    }

    // Videos: non-mp4 formats only — mp4 split is done in ViewModel via MediaMetadataRetriever
    val effectiveVideos: List<MediaItem>? get() {
        val fromMedia = media?.filter { item ->
            val uri = item.effectiveUri.lowercase()
            uri.endsWith(".mov") || uri.endsWith(".avi") ||
            uri.endsWith(".mkv") || uri.endsWith(".3gp")
        }
        return if (!fromMedia.isNullOrEmpty()) fromMedia else videos
    }

    // Audio: non-mp4 formats only — mp4 split is done in ViewModel via MediaMetadataRetriever
    val effectiveAudio: List<MediaItem>? get() {
        val fromMedia = media?.filter { item ->
            val uri = item.effectiveUri.lowercase()
            uri.endsWith(".mp3") || uri.endsWith(".m4a") || uri.endsWith(".aac") ||
            uri.endsWith(".ogg") || uri.endsWith(".wav") || uri.endsWith(".opus") ||
            uri.endsWith(".aiff")
        }
        return if (!fromMedia.isNullOrEmpty()) fromMedia
        else audioFiles ?: audioFilesCamel
    }

    // All mp4 items (ViewModel will split into voice/video using MediaMetadataRetriever)
    val allMp4Items: List<MediaItem>? get() =
        media?.filter { it.effectiveUri.lowercase().endsWith(".mp4") }

    val effectiveTimestamp: Long get() = when {
        timestampMs > 0 -> timestampMs
        timestamp > 9999999999L -> timestamp
        else -> timestamp * 1000L
    }

    val textContent: String? get() = content ?: text

    fun hasMedia(): Boolean = !media.isNullOrEmpty() || !photos.isNullOrEmpty() ||
            !videos.isNullOrEmpty() || !effectiveAudioFiles.isNullOrEmpty()

    fun getAllMediaItems(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        media?.let { items.addAll(it) }
        photos?.let { items.addAll(it) }
        videos?.let { items.addAll(it) }
        effectiveAudioFiles?.let { items.addAll(it) }
        files?.let { items.addAll(it) }
        gifs?.let { items.addAll(it) }
        sticker?.let(items::add)
        return items.distinctBy { it.effectiveUri }
    }
}

data class MediaItem(
    @SerializedName("uri") val uri: String = "",
    @SerializedName("url") val url: String? = null,
    @SerializedName("creation_timestamp") val creationTimestamp: Long = 0L,
    @SerializedName("thumbnail") val thumbnail: Thumbnail? = null,
    @SerializedName("duration_seconds") val durationSeconds: Double = 0.0
) {
    val effectiveUri: String get() = uri.ifEmpty { url ?: "" }
}

data class Thumbnail(
    @SerializedName("uri") val uri: String = ""
)

data class Reaction(
    @SerializedName("reaction") val reaction: String = "",
    @SerializedName("actor") val actor: String = ""
)

data class ReplyTo(
    @SerializedName("content") val content: String? = null,
    @SerializedName("sender_name") val senderName: String? = null
)

enum class MediaType { IMAGE, VIDEO, AUDIO, FILE, NONE }

sealed class ChatItem {
    data class DateHeader(val dateText: String, val dayText: String = dateText) : ChatItem()
    data class MessageItem(
        val message: Message,
        val isSent: Boolean,
        val senderInitial: String,
        val baseFolder: String,
        val isStarred: Boolean = false
    ) : ChatItem()
}