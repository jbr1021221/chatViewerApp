package com.messengerviewer.unified

import android.app.Application
import com.messengerviewer.VoiceNoteProgress
import com.messengerviewer.readVoiceSpeed
import com.messengerviewer.cycleVoiceSpeed
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class UnifiedLoadingState { IDLE, LOADING, SUCCESS, ERROR }

class UnifiedChatViewModel(app: Application) : AndroidViewModel(app) {

    val allMessages = MutableLiveData<List<UnifiedMessage>>()
    internal val timeline = MutableLiveData(UnifiedTimeline())
    val unavailableSources = MutableLiveData<List<UnifiedSource>>(emptyList())
    internal val incompleteInstagramSources = MutableLiveData<List<UnifiedSource>>(emptyList())
    val sourcesRemaining = MutableLiveData(0)
    val starred = MutableLiveData<Set<String>>(emptySet())
    internal var filter: UnifiedFilter = UnifiedFilter.All
        private set
    val loadingState = MutableLiveData(UnifiedLoadingState.IDLE)
    val currentPlayingUri = MutableLiveData<String?>()
    val currentProfile = MutableLiveData<PersonProfile?>()

    private var mediaPlayer: MediaPlayer? = null
    internal var searchQuery = ""
        private set

    private var loadJob: Job? = null
    private var filterJob: Job? = null
    private val starPrefs by lazy { getApplication<Application>().getSharedPreferences("unified_stars", Context.MODE_PRIVATE) }

    private data class SourceResult(val index: Int, val messages: List<UnifiedMessage>?, val incomplete: Boolean = false)

    fun loadProfile(context: Context, profile: PersonProfile) {
        val newPerson = currentProfile.value?.id != profile.id
        loadJob?.cancel()
        filterJob?.cancel()
        if (newPerson) {
            filter = UnifiedFilter.All
            searchQuery = ""
            allMessages.value = emptyList()
            timeline.value = UnifiedTimeline()
        }
        val sources = profile.sources.orEmpty()
        if (filter is UnifiedFilter.Source && sources.none { it.id == (filter as UnifiedFilter.Source).id } ||
            filter is UnifiedFilter.Platform && sources.none { it.platform == (filter as UnifiedFilter.Platform).platform }) {
            filter = UnifiedFilter.All
        }
        currentProfile.value = profile
        starred.value = starPrefs.getStringSet(profile.id, emptySet()).orEmpty().toSet()
        unavailableSources.value = emptyList()
        incompleteInstagramSources.value = emptyList()
        sourcesRemaining.value = sources.size
        loadingState.value = UnifiedLoadingState.LOADING

        val application = context.applicationContext
        loadJob = viewModelScope.launch {
            coroutineScope {
                val workers = Semaphore(3)
                val complete = Channel<SourceResult>(Channel.UNLIMITED)
                val batches = MutableList(sources.size) { emptyList<UnifiedMessage>() }
                val unavailable = mutableSetOf<Int>()
                val incomplete = mutableSetOf<Int>()
                sources.forEachIndexed { index, source ->
                    launch(Dispatchers.IO) {
                        workers.withPermit {
                            val result = try {
                                if (source.platform == ChatPlatform.INSTAGRAM) {
                                    val (rows, partial) = readUnifiedInstagram(application, source) { ensureActive() }
                                    SourceResult(index, rows, partial)
                                } else {
                                    val rows = readFileSource(application, profile.displayName, source) { ensureActive() }
                                    SourceResult(index, rows.sortedBy { it.timestamp })
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Could not load a ${source.platform} source (${e.javaClass.simpleName})")
                                SourceResult(index, null)
                            }
                            complete.send(result)
                        }
                    }
                }
                repeat(sources.size) {
                    val result = complete.receive()
                    if (result.messages == null) {
                        unavailable.add(result.index)
                        unavailableSources.value = sources.filterIndexed { index, _ -> index in unavailable }
                    } else {
                        batches[result.index] = result.messages
                        if (result.incomplete) {
                            incomplete.add(result.index)
                            incompleteInstagramSources.value = sources.filterIndexed { index, _ -> index in incomplete }
                        }
                    }
                    sourcesRemaining.value = sources.size - it - 1
                    if (result.messages != null || it == sources.lastIndex) {
                        allMessages.value = withContext(Dispatchers.Default) { mergeUnifiedSources(batches) }
                        updateTimeline()
                    }
                }
                if (sources.isEmpty()) {
                    allMessages.value = emptyList()
                    updateTimeline()
                }
                complete.close()
                loadingState.value = if (sources.isNotEmpty() && unavailable.size == sources.size)
                    UnifiedLoadingState.ERROR else UnifiedLoadingState.SUCCESS
            }
        }
    }

    private fun readFileSource(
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
                ChatPlatform.INSTAGRAM -> error("Instagram sources are opened as conversation folders")
            }
        }
    }

    internal fun selectFilter(selection: UnifiedFilter) {
        if (selection == filter) return
        filter = selection
        updateTimeline()
    }

    fun searchMessages(query: String) {
        val trimmed = query.trim()
        if (trimmed == searchQuery) return
        searchQuery = trimmed
        updateTimeline()
    }

    private fun updateTimeline() {
        val profile = currentProfile.value ?: return
        val rows = allMessages.value.orEmpty()
        val selection = filter
        val query = searchQuery
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            timeline.value = withContext(Dispatchers.Default) {
                buildUnifiedTimeline(rows, profile.sources.orEmpty(), profile.removeDuplicates, query, selection) {
                    ensureActive()
                }
            }
        }
    }

    fun toggleStar(id: String) {
        val profile = currentProfile.value ?: return
        val updated = starred.value.orEmpty().toMutableSet()
        if (!updated.add(id)) updated.remove(id)
        starPrefs.edit().putStringSet(profile.id, updated).apply()
        starred.value = updated.toSet()
    }

    fun starredMessages(): List<UnifiedMessage> {
        val rows = allMessages.value.orEmpty()
        val own = starred.value.orEmpty()
        val legacy = if (sourcesRemaining.value == 0 && unavailableSources.value.orEmpty().isEmpty())
            getApplication<Application>().getSharedPreferences("starred_messages", Context.MODE_PRIVATE)
                .getStringSet("timestamps", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
            else emptySet()
        val legacyIds = legacyUnifiedStars(rows, legacy)
        return rows.filter { it.id in own || it.id in legacyIds }
    }

    private var voiceTicker: Job? = null
    private var audioRequest: Job? = null
    private val voiceProgress = MutableLiveData<Pair<Uri, VoiceNoteProgress>?>(null)
    internal val whatsappVoiceProgress: androidx.lifecycle.LiveData<Pair<Uri, VoiceNoteProgress>?> = voiceProgress

    internal fun toggleWhatsAppVoice(uri: Uri) {
        if (currentPlayingUri.value == uri.toString() || voiceProgress.value?.first == uri) stopAudio()
        else playAudio(uri, trackWhatsApp = true)
    }

    internal fun cycleWhatsAppVoiceSpeed() {
        val player = mediaPlayer ?: return
        val uri = voiceProgress.value?.first ?: return
        if (voiceProgress.value?.second?.playing != true) return
        player.cycleVoiceSpeed()
        publishVoiceProgress(player, uri)
    }

    private fun publishVoiceProgress(player: MediaPlayer, uri: Uri) {
        if (mediaPlayer !== player) return
        val progress = runCatching {
            VoiceNoteProgress(player.currentPosition, player.duration, player.isPlaying, speed = player.readVoiceSpeed())
        }.getOrNull() ?: return
        voiceProgress.value = uri to progress
    }

    fun playAudio(uri: Uri) = playAudio(uri, trackWhatsApp = false)

    private fun playAudio(uri: Uri, trackWhatsApp: Boolean) {
        stopAudio()
        if (trackWhatsApp) voiceProgress.value = uri to VoiceNoteProgress(0, 0, false, preparing = true)
        audioRequest = viewModelScope.launch {
            val player = MediaPlayer()
            try {
                withContext(Dispatchers.IO) {
                    player.setDataSource(getApplication(), uri)
                    player.prepare()
                }
                mediaPlayer = player
                player.setOnCompletionListener { if (mediaPlayer === it) stopAudio() }
                player.setOnErrorListener { current, _, _ ->
                    if (mediaPlayer === current) stopAudio()
                    true
                }
                player.start()
                currentPlayingUri.value = uri.toString()
                if (trackWhatsApp) {
                    publishVoiceProgress(player, uri)
                    voiceTicker = viewModelScope.launch {
                        while (mediaPlayer === player) {
                            delay(120)
                            publishVoiceProgress(player, uri)
                        }
                    }
                }
            } catch (e: CancellationException) {
                if (mediaPlayer !== player) player.release()
                throw e
            } catch (_: Exception) {
                if (mediaPlayer === player) stopAudio()
                else {
                    player.release()
                    currentPlayingUri.value = null
                    if (trackWhatsApp) voiceProgress.value = null
                }
            }
        }
    }

    fun stopAudio() {
        audioRequest?.cancel()
        audioRequest = null
        voiceTicker?.cancel()
        voiceTicker = null
        val player = mediaPlayer
        mediaPlayer = null
        runCatching { player?.release() }
        currentPlayingUri.value = null
        voiceProgress.value = null
    }

    override fun onCleared() {
        super.onCleared()
        stopAudio()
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
