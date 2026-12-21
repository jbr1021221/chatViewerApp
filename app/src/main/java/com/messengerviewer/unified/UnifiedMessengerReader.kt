package com.messengerviewer.unified

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.messengerviewer.Conversation
import com.messengerviewer.Message
import java.io.Reader

private val gson = Gson()
private val messageAdapter = gson.getAdapter(Message::class.java)
private val participantsAdapter = gson.getAdapter(JsonArray::class.java)

/** Reads one Message at a time. Participants can appear before or after the message array. */
internal fun readUnifiedMessenger(
    reader: Reader,
    onParticipants: (List<String>) -> Unit = {},
    onMessage: (Message) -> Unit
): String {
    val json = JsonReader(reader).apply { isLenient = true }
    var participant = ""
    json.beginObject()
    while (json.hasNext()) {
        when (json.nextName()) {
            "participants" -> {
                val participants = participantsAdapter.read(json)
                val names = Conversation(participantsRaw = participants).participants.map { it.name }
                onParticipants(names)
                participant = names.lastOrNull().orEmpty()
            }
            "messages" -> {
                if (json.peek() == JsonToken.NULL) {
                    json.nextNull()
                    continue
                }
                json.beginArray()
                while (json.hasNext()) messageAdapter.read(json)?.let(onMessage)
                json.endArray()
            }
            else -> json.skipValue()
        }
    }
    json.endObject()
    check(json.peek() == JsonToken.END_DOCUMENT)
    return participant
}
