package com.messengerviewer.unified

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import com.messengerviewer.archiveChildren
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.messengerviewer.whatsapp.WhatsAppMediaType
import com.messengerviewer.whatsapp.WhatsAppParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class UnifiedLoadingState { IDLE, LOADING, SUCCESS, ERROR }

class UnifiedChatViewModel(app: Application) : AndroidViewModel(app) {

    val allMessages = MutableLiveData<List<UnifiedMessage>>()
    val chatItems = MutableLiveData<List<UnifiedChatItem>>()
    val activePlatformFilter = MutableLiveData<ChatPlatform?>(null)
    val loadingState = MutableLiveData(UnifiedLoadingState.IDLE)
    val currentPlayingUri = MutableLiveData<String?>()
    val currentProfile = MutableLiveData<PersonProfile?>()

    private var mediaPlayer: MediaPlayer? = null
    private var searchQuery = ""

    private var loadJob: Job? = null

    fun loadProfile(context: Context, profile: PersonProfile) {
        loadJob?.cancel()
        currentProfile.value = profile
        loadingState.value = UnifiedLoadingState.LOADING
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            val messages = mutableListOf<UnifiedMessage>()
            for (source in profile.sources.orEmpty()) {
                ensureActive()
                try {
                    messages.addAll(readSource(context, profile.displayName, source) { ensureActive() })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not load a ${source.platform} source (${e.javaClass.simpleName})")
                }
            }

            // The stable sort preserves source order and the original row order when times match.
            messages.sortBy { it.timestamp }
            ensureActive()
            allMessages.postValue(messages)
            applyFilters(messages, activePlatformFilter.value, searchQuery)
            loadingState.postValue(UnifiedLoadingState.SUCCESS)
        }
    }

    private fun readSource(
        context: Context,
        contactName: String,
        source: UnifiedSource,
        checkActive: () -> Unit
    ): List<UnifiedMessage> {
        val mediaFolder = source.mediaFolderUri?.let { folder -> lazy { indexMedia(context, Uri.parse(folder)) } }
        val chatFolder = source.chatFolderUri?.let { folder -> lazy { indexMedia(context, Uri.parse(folder)) } }
        val ids = UnifiedMessageIds(source.id)
        val stream = context.contentResolver.openInputStream(Uri.parse(source.exportUri))
            ?: error("Source could not be opened")
        return stream.bufferedReader().use { reader ->
            when (source.platform) {
                ChatPlatform.WHATSAPP -> {
                    val parsed = WhatsAppParser.parse(reader, "")
                    val owner = source.myName ?: detectWaOwner(parsed.messages.asSequence()
                        .filterNot { it.isSystem }.map { it.senderName }, contactName)
                    buildList {
                        for (message in parsed.messages) {
                            checkActive()
                            if (message.isSystem) continue
                            add(UnifiedMessage(
                                id = ids.next(message.exportTimestamp ?: message.timestamp.toString(),
                                    message.senderName, message.textContent, message.mediaFileName),
                                sourceId = source.id,
                                platform = source.platform,
                                timestamp = message.timestamp,
                                senderName = message.senderName,
                                // Retain legacy alignment until the user explicitly selects Me.
                                isSent = message.senderName.equals(owner, ignoreCase = true) == (source.myName != null),
                                textContent = message.textContent,
                                mediaType = message.mediaType.toUnified(),
                                mediaFileName = message.mediaFileName,
                                mediaUri = resolveMedia(context, message.mediaFileName, null, mediaFolder, chatFolder)
                            ))
                        }
                    }
                }
                ChatPlatform.MESSENGER -> {
                    val messages = mutableListOf<UnifiedMessage>()
                    val legacyParticipant = readUnifiedMessenger(reader) { message ->
                        checkActive()
                        val sender = message.effectiveSenderName
                        val time = message.effectiveTimestamp
                        val audio = message.effectiveAudio?.firstOrNull()?.effectiveUri
                        val image = message.effectivePhotos?.firstOrNull()?.effectiveUri
                            ?: message.gifs?.firstOrNull()?.effectiveUri ?: message.sticker?.effectiveUri
                        val video = message.effectiveVideos?.firstOrNull()?.effectiveUri
                            ?: message.allMp4Items?.firstOrNull()?.effectiveUri
                        val rawUri = audio ?: image ?: video ?: message.files?.firstOrNull()?.effectiveUri
                        val fileName = if (message.isUnsent) null else fileNameFrom(rawUri)
                        val mediaType = when {
                            message.isUnsent -> UnifiedMediaType.NONE
                            !message.effectiveAudio.isNullOrEmpty() -> UnifiedMediaType.AUDIO
                            !message.effectivePhotos.isNullOrEmpty() || !message.gifs.isNullOrEmpty() ||
                                message.sticker != null -> UnifiedMediaType.IMAGE
                            !message.effectiveVideos.isNullOrEmpty() ||
                                !message.allMp4Items.isNullOrEmpty() -> UnifiedMediaType.VIDEO
                            !message.files.isNullOrEmpty() -> UnifiedMediaType.FILE
                            else -> UnifiedMediaType.NONE
                        }
                        messages.add(UnifiedMessage(
                            id = ids.next(time.toString(), sender, message.textContent, rawUri, message.isUnsent),
                            sourceId = source.id,
                            platform = source.platform,
                            timestamp = time,
                            senderName = sender,
                            isSent = false,
                            textContent = message.textContent.takeUnless { message.isUnsent },
                            mediaType = mediaType,
                            mediaFileName = fileName,
                            mediaUri = if (message.isUnsent) null else
                                resolveMedia(context, fileName, rawUri, mediaFolder, chatFolder),
                            reply = message.repliedTo.takeUnless { message.isUnsent },
                            reactions = if (message.isUnsent) emptyList() else message.reactions.orEmpty().map { it.reaction },
                            isUnsent = message.isUnsent
                        ))
                    }
                    val owner = source.myName ?: legacyParticipant
                    for (index in messages.indices) {
                        checkActive()
                        val message = messages[index]
                        val matchesOwner = message.senderName.equals(owner, ignoreCase = true)
                        if (matchesOwner == (source.myName != null)) messages[index] = message.copy(isSent = true)
                    }
                    messages
                }
                ChatPlatform.INSTAGRAM -> error("Unsupported Unified Chat source")
            }
        }
    }

    fun filterByPlatform(platform: ChatPlatform?) {
        activePlatformFilter.value = platform
        applyFilters(allMessages.value ?: return, platform, searchQuery)
    }

    fun searchMessages(query: String) {
        searchQuery = query
        applyFilters(allMessages.value ?: return, activePlatformFilter.value, query)
    }

    fun playAudio(uri: Uri) {
        stopAudio()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val player = MediaPlayer()
                player.setDataSource(getApplication(), uri)
                player.prepare()
                withContext(Dispatchers.Main) {
                    mediaPlayer = player
                    currentPlayingUri.value = uri.toString()
                    player.start()
                    player.setOnCompletionListener {
                        currentPlayingUri.value = null
                        mediaPlayer = null
                    }
                    player.setOnErrorListener { _, _, _ ->
                        currentPlayingUri.value = null
                        mediaPlayer = null
                        true
                    }
                }
            } catch (e: Exception) {
                Log.w("Unified_Audio", "Playback failed (${e.javaClass.simpleName})")
                withContext(Dispatchers.Main) { currentPlayingUri.value = null }
            }
        }
    }

    fun stopAudio() {
        try { mediaPlayer?.apply { if (isPlaying) stop(); release() } } catch (_: Exception) {}
        mediaPlayer = null
        currentPlayingUri.value = null
    }

    override fun onCleared() {
        super.onCleared()
        stopAudio()
    }

    private fun applyFilters(all: List<UnifiedMessage>, platform: ChatPlatform?, query: String) {
        val filtered = all
            .filter { platform == null || it.platform == platform }
            .filter { query.isEmpty() || it.textContent?.contains(query, ignoreCase = true) == true }
        chatItems.postValue(buildChatItems(filtered))
    }

    private fun detectWaOwner(senders: Sequence<String>, contactName: String): String {
        return senders.groupingBy { it }.eachCount()
            .filter { !it.key.equals(contactName, ignoreCase = true) }
            .maxByOrNull { it.value }?.key ?: ""
    }

    // Index on first access. Preserve direct-file priority and the original depth limit.
    private fun indexMedia(context: Context, root: Uri): Map<String, Uri> = buildMap {
        fun visit(folder: Uri, depth: Int) {
            val children = context.archiveChildren(folder)
            for (child in children) {
                if (!child.isDirectory) putIfAbsent(normalizeFileName(child.name), child.uri)
            }
            if (depth < 3) children.filter { it.isDirectory }.forEach { visit(it.uri, depth + 1) }
        }
        visit(root, 0)
    }

    private fun resolveMedia(
        context: Context,
        fileName: String?,
        rawUri: String?,
        primaryFolder: Lazy<Map<String, Uri>>?,
        fallbackFolder: Lazy<Map<String, Uri>>?
    ): String? {
        val candidates = listOfNotNull(fileName, fileNameFrom(rawUri)).distinct()
        for (candidate in candidates) {
            val key = normalizeFileName(candidate)
            val found = primaryFolder?.value?.get(key) ?: fallbackFolder?.value?.get(key)
            if (found != null) return found.toString()
        }

        return usableRawUri(context, rawUri)
    }

    private fun usableRawUri(context: Context, rawUri: String?): String? {
        if (rawUri.isNullOrBlank()) return null
        return try {
            val uri = Uri.parse(rawUri)
            when {
                uri.scheme == "content" -> context.contentResolver.openFileDescriptor(uri, "r")
                    ?.use { rawUri }
                uri.scheme == "file" -> if (File(uri.path ?: "").exists()) rawUri else null
                uri.scheme == null && rawUri.startsWith("/") && File(rawUri).exists() ->
                    Uri.fromFile(File(rawUri)).toString()
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fileNameFrom(rawUri: String?): String? {
        if (rawUri.isNullOrBlank()) return null
        val cleaned = rawUri.substringBefore("?").substringBefore("#")
        val name = cleaned.substringAfterLast('/').substringAfterLast(':').trim()
        return if (name.isBlank()) null else decodeName(name)
    }

    private fun normalizeFileName(name: String): String =
        decodeName(name).trim().lowercase(Locale.US)

    private fun decodeName(name: String): String =
        try {
            URLDecoder.decode(name, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            name
        }

    private fun buildChatItems(messages: List<UnifiedMessage>): List<UnifiedChatItem> {
        val items = mutableListOf<UnifiedChatItem>()
        var lastDate = ""
        var lastPlatform: ChatPlatform? = null
        val dateFmt = SimpleDateFormat("MMMM d, yyyy", Locale.getDefault())

        messages.forEach { msg ->
            val dateStr = dateFmt.format(Date(msg.timestamp))
            if (dateStr != lastDate) {
                items.add(UnifiedChatItem.DateHeader(dateStr))
                lastDate = dateStr
            }
            if (lastPlatform != null && lastPlatform != msg.platform) {
                val (label, color) = when (msg.platform) {
                    ChatPlatform.WHATSAPP -> "Continued on WhatsApp" to "#25D366"
                    ChatPlatform.MESSENGER -> "Continued on Messenger" to "#0084FF"
                    ChatPlatform.INSTAGRAM -> "Continued on Instagram" to "#C13584"
                }
                items.add(UnifiedChatItem.PlatformDivider(label, color))
            }
            lastPlatform = msg.platform
            items.add(UnifiedChatItem.MessageItem(msg))
        }
        return items
    }

    companion object {
        private const val TAG = "UnifiedChat"
    }
}

private fun WhatsAppMediaType.toUnified() = when (this) {
    WhatsAppMediaType.NONE -> UnifiedMediaType.NONE
    WhatsAppMediaType.IMAGE -> UnifiedMediaType.IMAGE
    WhatsAppMediaType.VIDEO -> UnifiedMediaType.VIDEO
    WhatsAppMediaType.AUDIO -> UnifiedMediaType.AUDIO
    WhatsAppMediaType.DOCUMENT -> UnifiedMediaType.FILE
}
