package com.messengerviewer

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.Reader

internal data class ArchivePreview(
    val title: String,
    val initial: String,
    val count: Int,
    val text: String,
    val timestamp: Long
)

private fun JsonReader.scalar(): String? = when (peek()) {
    JsonToken.STRING, JsonToken.NUMBER -> nextString()
    else -> { skipValue(); null }
}

// Keep only the final message's preview, even for exports with millions of messages.
internal fun readPreview(reader: Reader, fallback: String): ArchivePreview = with(JsonReader(reader)) {
    var title: String? = null
    var alternate: String? = null
    var participant: String? = null
    var count = 0
    var preview = "..."
    var time = 0L
    beginObject()
    while (hasNext()) {
        when (nextName()) {
            "threadName" -> title = scalar()
            "thread_name" -> alternate = scalar()
            "participants" -> if (peek() == JsonToken.BEGIN_ARRAY) {
                beginArray()
                if (hasNext()) {
                    if (peek() == JsonToken.BEGIN_OBJECT) {
                        beginObject()
                        while (hasNext()) {
                            if (nextName() == "name") participant = scalar() else skipValue()
                        }
                        endObject()
                    } else participant = scalar()
                }
                while (hasNext()) skipValue()
                endArray()
            } else skipValue()
            "messages" -> if (peek() == JsonToken.BEGIN_ARRAY) {
                beginArray()
                while (hasNext()) {
                    count++
                    var text: String? = null
                    var content: String? = null
                    var timestamp: Long? = null
                    var millis: Long? = null
                    var media = false
                    beginObject()
                    while (hasNext()) {
                        when (nextName()) {
                            "text" -> text = scalar()
                            "content" -> content = scalar()
                            "timestamp" -> timestamp = scalar()?.toLongOrNull()
                            "timestamp_ms" -> millis = scalar()?.toLongOrNull()
                            "media" -> if (peek() == JsonToken.BEGIN_ARRAY) {
                                beginArray()
                                media = hasNext()
                                while (hasNext()) skipValue()
                                endArray()
                            } else skipValue()
                            else -> skipValue()
                        }
                    }
                    endObject()
                    preview = text ?: content ?: if (media) "📎 Media" else "..."
                    time = timestamp ?: millis ?: 0L
                }
                endArray()
            } else skipValue()
            else -> skipValue()
        }
    }
    endObject()
    check(peek() == JsonToken.END_DOCUMENT)
    val name = title ?: alternate ?: fallback
    ArchivePreview(name, (participant ?: name).firstOrNull()?.toString() ?: "?", count, preview.take(80), time)
}

internal fun isMessengerArchiveFile(name: String, directory: Boolean): Boolean =
    !directory && name.endsWith(".json")
