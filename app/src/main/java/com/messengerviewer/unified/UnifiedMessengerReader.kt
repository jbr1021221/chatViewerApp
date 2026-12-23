package com.messengerviewer.unified

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.messengerviewer.Conversation
import com.messengerviewer.Message
import java.io.Reader

private val gson = Gson()
private val messageAdapter = gson.getAdapter(Message::class.java)
private val participantsAdapter = gson.getAdapter(JsonArray::class.java)
private val elementAdapter = gson.getAdapter(JsonElement::class.java)

/** Reads one Message at a time. Participants can appear before or after the message array. */
internal fun readUnifiedMessenger(
    reader: Reader,
    onParticipants: (List<String>) -> Unit = {},
    onMessage: (Message) -> Unit
): String {
    var participant = ""
    readMetaArchive(
        reader,
        lenient = true,
        onParticipants = { names ->
            onParticipants(names)
            participant = names.lastOrNull().orEmpty()
        },
        readMessage = messageAdapter::read,
        onMessage = onMessage
    )
    return participant
}

internal fun readMetaMessageObject(json: JsonReader): JsonElement = elementAdapter.read(json)

internal fun decodeMetaMessage(fields: JsonElement): Message = messageAdapter.fromJsonTree(fields)

internal fun <T : Any> readMetaArchive(
    reader: Reader,
    lenient: Boolean,
    onParticipants: (List<String>) -> Unit,
    readMessage: (JsonReader) -> T?,
    onTitle: ((String) -> Unit)? = null,
    requireMessages: Boolean = false,
    messageLimit: Int? = null,
    onMessage: (T) -> Unit
) {
    val json = JsonReader(reader).apply { isLenient = lenient }
    var hasMessageArray = false
    var recordsRead = 0
    json.beginObject()
    while (json.hasNext()) {
        when (json.nextName()) {
            "title" -> {
                if (onTitle != null && json.peek() == JsonToken.STRING) onTitle(json.nextString())
                else json.skipValue()
            }
            "participants" -> {
                val participants = participantsAdapter.read(json)
                val names = Conversation(participantsRaw = participants).participants.map { it.name }
                onParticipants(names)
            }
            "messages" -> {
                if (json.peek() == JsonToken.NULL) {
                    json.nextNull()
                    continue
                }
                json.beginArray()
                hasMessageArray = true
                while (json.hasNext()) {
                    readMessage(json)?.let(onMessage)
                    if (messageLimit != null && ++recordsRead >= messageLimit) return
                }
                json.endArray()
            }
            else -> json.skipValue()
        }
    }
    json.endObject()
    check(json.peek() == JsonToken.END_DOCUMENT)
    check(!requireMessages || hasMessageArray)
}
