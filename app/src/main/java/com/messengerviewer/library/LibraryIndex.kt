package com.messengerviewer.library

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.messengerviewer.imports.ImportedArchives
import com.messengerviewer.imports.ZipPaths
import com.messengerviewer.instagram.InstagramArchiveDocuments
import com.messengerviewer.instagram.inferInstagramOwner
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.whatsapp.WhatsAppParser
import java.io.File
import java.io.Reader

/** What an imported archive turned out to be. */
internal enum class LibraryKind(val platform: ChatPlatform?) {
    /** One JSON file per chat (Messenger's chat download). */
    MESSENGER_JSON(ChatPlatform.MESSENGER),
    /** Facebook "Download your information" in JSON: messages/<section>/<chat>/message_N.json. */
    FACEBOOK_JSON(ChatPlatform.MESSENGER),
    INSTAGRAM_JSON(ChatPlatform.INSTAGRAM),
    WHATSAPP(ChatPlatform.WHATSAPP),
    /** A Facebook or Instagram download in HTML format, which the app cannot read. */
    META_HTML(null),
    UNKNOWN(null)
}

/** One chat inside an import, ready to become a Unified source. */
internal data class LibraryChat(
    val importId: String,
    val platform: ChatPlatform,
    val title: String,
    val participants: List<String>,
    val messageCount: Int,
    val firstTimestamp: Long,
    val lastTimestamp: Long,
    /** A file link (Messenger JSON, WhatsApp TXT) or a folder link (Facebook/Instagram chat folder). */
    val exportUri: String,
    /** Folder whose files are the chat's media, when it is not the export folder itself. */
    val chatFolderUri: String?,
    /** inbox, message_requests, archived_threads… for Facebook and Instagram; empty otherwise. */
    val section: String = ""
)

internal data class LibraryEntry(
    val info: ImportedArchives.Info,
    val kind: LibraryKind,
    val chats: List<LibraryChat>,
    /** The account's own name: chosen by the user, else inferred from the chats, else null. */
    val owner: String?,
    val ownerChosen: Boolean
)

/** Detection and summary rules, free of Android types so they can be unit-tested. */
internal object LibraryRules {
    private val metaPart = Regex("""(^|/)messages/([^/]+)/([^/]+)/message_\d+\.(json|html)$""")

    fun detect(files: List<String>, importName: String): LibraryKind {
        val meta = files.mapNotNull { metaPart.find(it) }
        val metaJson = meta.filter { it.groupValues[4] == "json" }
        if (metaJson.isNotEmpty()) {
            val instagram = files.any { it.contains("your_instagram_activity/") } ||
                importName.startsWith("instagram", ignoreCase = true)
            return if (instagram) LibraryKind.INSTAGRAM_JSON else LibraryKind.FACEBOOK_JSON
        }
        if (meta.isNotEmpty()) return LibraryKind.META_HTML
        val names = files.map { it.substringAfterLast('/') }
        if (names.any { it.endsWith(".txt", ignoreCase = true) } && names.none { it.endsWith(".json", ignoreCase = true) })
            return LibraryKind.WHATSAPP
        if (names.any { it.endsWith(".json", ignoreCase = true) }) return LibraryKind.MESSENGER_JSON
        return LibraryKind.UNKNOWN
    }

    /** Chat folders of a Facebook or Instagram download, with their section (inbox, requests…). */
    fun metaChats(files: List<String>): List<Pair<String, String>> = files.mapNotNull { path ->
        metaPart.find(path)?.takeIf { it.groupValues[4] == "json" && path.endsWith("message_1.json") }
            ?.let { path.substringBeforeLast('/') to it.groupValues[2] }
    }.distinct().sortedBy { it.first }

    data class MessengerSummary(val title: String?, val participants: List<String>, val count: Int,
                                val first: Long, val last: Long)

    /** One streaming pass over a Messenger chat file: title, people, message count and dates. */
    fun summarizeMessenger(reader: Reader): MessengerSummary = with(JsonReader(reader)) {
        isLenient = true
        var title: String? = null
        val people = linkedSetOf<String>()
        var count = 0
        var first = 0L
        var last = 0L
        fun text(): String? = when (peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> nextString()
            else -> { skipValue(); null }
        }
        beginObject()
        while (hasNext()) {
            when (nextName()) {
                "threadName", "thread_name", "title" -> text()?.takeIf { it.isNotBlank() }?.let { if (title == null) title = it }
                "participants" -> if (peek() == JsonToken.BEGIN_ARRAY) {
                    beginArray()
                    while (hasNext()) when (peek()) {
                        JsonToken.STRING -> nextString().takeIf { it.isNotBlank() }?.let(people::add)
                        JsonToken.BEGIN_OBJECT -> {
                            beginObject()
                            while (hasNext()) if (nextName() == "name") text()?.takeIf { it.isNotBlank() }?.let(people::add) else skipValue()
                            endObject()
                        }
                        else -> skipValue()
                    }
                    endArray()
                } else skipValue()
                "messages" -> if (peek() == JsonToken.BEGIN_ARRAY) {
                    beginArray()
                    while (hasNext()) {
                        if (peek() != JsonToken.BEGIN_OBJECT) { skipValue(); continue }
                        var millis = 0L
                        var seconds = 0L
                        beginObject()
                        while (hasNext()) when (nextName()) {
                            "timestamp_ms" -> millis = text()?.toLongOrNull() ?: 0L
                            "timestamp" -> seconds = text()?.toLongOrNull() ?: 0L
                            "sender_name", "senderName" -> text()?.takeIf { it.isNotBlank() }?.let(people::add)
                            else -> skipValue()
                        }
                        endObject()
                        count++
                        val time = when {
                            millis > 0 -> millis
                            seconds > 9_999_999_999L -> seconds
                            else -> seconds * 1000L
                        }
                        if (time > 0) {
                            if (first == 0L || time < first) first = time
                            if (time > last) last = time
                        }
                    }
                    endArray()
                } else skipValue()
                else -> skipValue()
            }
        }
        endObject()
        MessengerSummary(title, people.toList(), count, first, last)
    }

    /** The title for a Messenger chat file: its own title, else the file name tidied up. */
    fun messengerTitle(summary: MessengerSummary, fileName: String, owner: String?): String =
        summary.title?.takeIf { it.isNotBlank() }
            ?: summary.participants.filterNot { it.equals(owner, ignoreCase = true) }.joinToString(", ").takeIf { it.isNotBlank() }
            ?: fileName.removeSuffix(".json").replace(Regex("_\\d+$"), "").replace('_', ' ')

    /**
     * WhatsApp exports are usually one chat each, so "most chats" cannot find the owner. Use the
     * single participant who is not the contact, when every chat in the import agrees on it.
     */
    fun whatsappOwner(chats: List<Pair<String, List<String>>>): String? {
        val candidates = chats.map { (contact, people) ->
            people.filterNot { it.equals(contact, ignoreCase = true) || contact.contains(it, ignoreCase = true) }
                .distinct().singleOrNull()
        }
        val first = candidates.firstOrNull() ?: return null
        return first.takeIf { candidates.all { it == first } }
    }

    /**
     * What the picker lists: chats with at least one message, each chat once even when the same
     * download was imported twice (the first import wins), newest conversation first.
     */
    internal fun forPicker(chats: List<PickedChat>): List<PickedChat> = chats
        .filter { it.chat.messageCount != 0 }
        .distinctBy { with(it.chat) { listOf(platform, title, messageCount, firstTimestamp, lastTimestamp, participants) } }
        .sortedByDescending { it.chat.lastTimestamp }

    /** Matching for the picker's search: every word must appear in the title or a participant. */
    fun matches(chat: LibraryChat, query: String): Boolean {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val haystack = (listOf(chat.title) + chat.participants).joinToString(" ").lowercase()
        return words.all { haystack.contains(it) }
    }
}

/** Builds and caches the chat list of each import; owner choices are kept in preferences. */
internal object LibraryIndex {
    private const val CACHE = "library-v1.json"
    private const val PREFS = "library"
    private val gson = Gson()

    private data class Cached(val kind: LibraryKind, val chats: List<LibraryChat>, val inferredOwner: String?)

    fun chosenOwner(context: Context, id: String): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("owner:$id", null)

    fun chooseOwner(context: Context, id: String, name: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (name == null) remove("owner:$id") else putString("owner:$id", name)
        }.apply()
    }

    /** Reads (or builds once) the index of one import. Call off the main thread. */
    fun load(context: Context, info: ImportedArchives.Info, checkActive: () -> Unit = {}): LibraryEntry {
        val cacheFile = File(File(ImportedArchives.root(context), info.id), CACHE)
        val cached = runCatching { cacheFile.reader().use { gson.fromJson(it, Cached::class.java) } }.getOrNull()
            ?.takeIf { it.kind != null && it.chats != null }
            ?: build(context, info, checkActive).also { built ->
                runCatching { cacheFile.writer().use { gson.toJson(built, it) } }
            }
        val chosen = chosenOwner(context, info.id)
        return LibraryEntry(info, cached.kind, cached.chats, chosen ?: cached.inferredOwner, chosen != null)
    }

    private fun build(context: Context, info: ImportedArchives.Info, checkActive: () -> Unit): Cached {
        val files = ImportedArchives.files(context, info)
        val kind = LibraryRules.detect(files, info.name)
        val chats = when (kind) {
            LibraryKind.MESSENGER_JSON -> messengerChats(context, info, files, checkActive)
            LibraryKind.FACEBOOK_JSON, LibraryKind.INSTAGRAM_JSON -> metaChats(context, info, files, kind, checkActive)
            LibraryKind.WHATSAPP -> whatsappChats(context, info, files, checkActive)
            else -> emptyList()
        }
        val owner = inferInstagramOwner(chats.filter { it.section.isEmpty() || it.section == "inbox" }.map { it.participants })
            ?: if (kind == LibraryKind.WHATSAPP) LibraryRules.whatsappOwner(chats.map { it.title to it.participants }) else null
        // Titles that fell back to participant lists read better without the owner's own name.
        val tidy = if (owner == null || kind != LibraryKind.MESSENGER_JSON) chats else chats.map { chat ->
            if (chat.title == chat.participants.joinToString(", ")) chat.copy(
                title = chat.participants.filterNot { it.equals(owner, ignoreCase = true) }.joinToString(", ").ifBlank { chat.title }
            ) else chat
        }
        return Cached(kind, tidy, owner)
    }

    private fun messengerChats(context: Context, info: ImportedArchives.Info, files: List<String>,
                               checkActive: () -> Unit): List<LibraryChat> {
        val folder = ZipPaths.bestFolder(files) { it.endsWith(".json", ignoreCase = true) } ?: return emptyList()
        val folderUri = ImportedArchives.folderUri(context, info, folder).toString()
        val base = File(File(File(ImportedArchives.root(context), info.id), info.name), folder)
        return base.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".json", ignoreCase = true) }
            .sortedBy { it.name }
            .mapNotNull { file ->
                checkActive()
                val summary = runCatching { file.bufferedReader().use(LibraryRules::summarizeMessenger) }.getOrNull()
                    ?: return@mapNotNull null
                val relative = if (folder.isEmpty()) file.name else "$folder/${file.name}"
                LibraryChat(info.id, ChatPlatform.MESSENGER, LibraryRules.messengerTitle(summary, file.name, null),
                    summary.participants, summary.count, summary.first, summary.last,
                    ImportedArchives.documentUri(context, info, relative).toString(), folderUri)
            }
    }

    private fun metaChats(context: Context, info: ImportedArchives.Info, files: List<String>, kind: LibraryKind,
                          checkActive: () -> Unit): List<LibraryChat> {
        val documents = InstagramArchiveDocuments(context)
        return LibraryRules.metaChats(files).mapNotNull { (folder, section) ->
            checkActive()
            val uri = ImportedArchives.folderUri(context, info, folder)
            val fallback = folder.substringAfterLast('/').replace(Regex("_\\d+$"), "").replace('_', ' ')
            val summary = runCatching { documents.summary(documents.openThread(uri, fallback), checkActive).archive }
                .getOrNull() ?: return@mapNotNull null
            LibraryChat(info.id, requireNotNull(kind.platform), summary.preview.title.ifBlank { fallback },
                summary.participants, summary.preview.count, summary.firstTimestamp ?: 0L,
                summary.preview.timestamp, uri.toString(), null, section)
        }
    }

    private fun whatsappChats(context: Context, info: ImportedArchives.Info, files: List<String>,
                              checkActive: () -> Unit): List<LibraryChat> {
        val base = File(File(ImportedArchives.root(context), info.id), info.name)
        return files.filter { it.endsWith(".txt", ignoreCase = true) }.mapNotNull { relative ->
            checkActive()
            val name = relative.substringAfterLast('/')
            val parsed = runCatching { File(base, relative).reader().use { WhatsAppParser.parse(it, name) } }.getOrNull()
                ?: return@mapNotNull null
            val messages = parsed.messages.filterNot { it.isSystem }
            if (messages.isEmpty()) return@mapNotNull null
            val folder = relative.substringBeforeLast('/', "")
            LibraryChat(info.id, ChatPlatform.WHATSAPP, WhatsAppParser.extractContactName(name), parsed.participants,
                messages.size, messages.minOf { it.timestamp }, messages.maxOf { it.timestamp },
                ImportedArchives.documentUri(context, info, relative).toString(),
                ImportedArchives.folderUri(context, info, folder).toString())
        }
    }

    /** The chat's title when [exportUri] points into the library; null for chats linked in place. */
    fun titleFor(context: Context, exportUri: String): String? {
        if (!exportUri.contains(ImportedArchives.authority(context))) return null
        return ImportedArchives.list(context).firstNotNullOfOrNull { info ->
            if (!exportUri.contains("/${info.id}%2F")) null
            else runCatching { load(context, info).chats.firstOrNull { it.exportUri == exportUri }?.title }.getOrNull()
        }
    }

    /** All participants of an import, most frequent first: the choices for "which name is you". */
    fun people(entry: LibraryEntry): List<String> =
        entry.chats.flatMap { it.participants.distinct() }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }

    fun uriOf(chat: LibraryChat): Uri = Uri.parse(chat.exportUri)
}
