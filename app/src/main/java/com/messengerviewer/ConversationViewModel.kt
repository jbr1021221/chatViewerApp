package com.messengerviewer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.messengerviewer.instagram.InstagramArchiveDocuments
import com.messengerviewer.instagram.InstagramSharedMedia
import com.messengerviewer.instagram.InstagramMediaIndex
import com.messengerviewer.instagram.instagramThreadKey
import com.messengerviewer.instagram.PendingInstagramReelRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

enum class LoadingState { IDLE, LOADING, SUCCESS, ERROR }

class ConversationViewModel : ViewModel() {

    private val _loadingState = MutableLiveData(LoadingState.IDLE)
    val loadingState: LiveData<LoadingState> = _loadingState

    private val _errorMessage = MutableLiveData<String>()
    val errorMessage: LiveData<String> = _errorMessage

    private val _conversation = MutableLiveData<Conversation>()
    val conversation: LiveData<Conversation> = _conversation

    private val _archiveOwner = MutableLiveData("")
    internal val archiveOwner: LiveData<String> = _archiveOwner

    internal fun setArchiveOwner(name: String) {
        _archiveOwner.value = name
    }

    private val _allMessages = MutableLiveData<List<Message>>()
    val allMessages: LiveData<List<Message>> = _allMessages

    private val _voiceMessages = MutableLiveData<List<Pair<Message, String>>>()
    val voiceMessages: LiveData<List<Pair<Message, String>>> = _voiceMessages

    private val _videoMessages = MutableLiveData<List<Pair<Message, String>>>()
    val videoMessages: LiveData<List<Pair<Message, String>>> = _videoMessages

    private val _imageMessages = MutableLiveData<List<Pair<Message, String>>>()
    val imageMessages: LiveData<List<Pair<Message, String>>> = _imageMessages

    private val _baseFolderUri = MutableLiveData<String>()
    val baseFolderUri: LiveData<String> = _baseFolderUri

    private val _linkMessages = MutableLiveData<List<Pair<Message, String>>>()
    val linkMessages: LiveData<List<Pair<Message, String>>> = _linkMessages

    private val _jumpToTarget = MutableLiveData<Long?>()
    val jumpToTarget: LiveData<Long?> = _jumpToTarget

    private val _exactJumpTarget = MutableLiveData<Message?>(null)
    internal val exactJumpTarget: LiveData<Message?> = _exactJumpTarget
    internal var instagramSharedMedia = InstagramSharedMedia(emptyList())
        private set
    private val pendingInstagramReel = PendingInstagramReelRequest()

    internal fun requestInstagramReel(message: Message) = pendingInstagramReel.set(message)

    internal fun consumeInstagramReelRequest(): Message? = pendingInstagramReel.consume()

    internal fun jumpToInstagramMessage(message: Message) {
        _exactJumpTarget.value = message
    }

    internal fun finishInstagramJump() {
        _exactJumpTarget.value = null
    }

    private val _isJumping = MutableLiveData<Boolean>(false)
    val isJumping: LiveData<Boolean> = _isJumping

    private val _starredTimestamps = MutableLiveData<Set<Long>>(emptySet())
    val starredTimestamps: LiveData<Set<Long>> = _starredTimestamps

    private val _starredMessages = MutableLiveData<List<Pair<Message, String>>>()
    val starredMessages: LiveData<List<Pair<Message, String>>> = _starredMessages

    fun performJump(timestamp: Long) {
        _isJumping.value = true
        viewModelScope.launch {
            // Fake loading time to show the overlay and make the jump "feel" substantial
            kotlinx.coroutines.delay(400) 
            withContext(Dispatchers.Main) {
                _jumpToTarget.value = timestamp
                // Wait for jump and highlight animation to settle
                kotlinx.coroutines.delay(200)
                _isJumping.value = false
                _jumpToTarget.value = null
            }
        }
    }

    // --- Centralized Audio Playback ---
    private var mediaPlayer: android.media.MediaPlayer? = null
    private var pendingAudioUri: String? = null
    private val durationCache = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val _currentPlayingUri = MutableLiveData<String?>(null)
    val currentPlayingUri: LiveData<String?> = _currentPlayingUri

    fun playAudio(context: Context, uri: String, onComplete: () -> Unit) {
        if (_currentPlayingUri.value == uri || pendingAudioUri == uri) {
            stopAudio()
            return
        }
        stopAudio()
        val player = android.media.MediaPlayer()
        mediaPlayer = player
        pendingAudioUri = uri
        try {
            player.setDataSource(context, Uri.parse(uri))
            player.setOnPreparedListener {
                if (mediaPlayer === it) {
                    pendingAudioUri = null
                    it.start()
                    _currentPlayingUri.value = uri
                }
            }
            player.setOnCompletionListener {
                if (mediaPlayer === it) {
                    stopAudio()
                    onComplete()
                }
            }
            player.setOnErrorListener { failed, _, _ ->
                if (mediaPlayer === failed) stopAudio()
                true
            }
            player.prepareAsync()
        } catch (e: Exception) {
            stopAudio()
            android.util.Log.w("AUDIO", "Could not open an archived voice note", e)
        }
    }

    /** Position and length in ms of the voice note playing now, or null. */
    internal fun audioProgress(uri: String): Pair<Int, Int>? {
        val player = mediaPlayer ?: return null
        if (_currentPlayingUri.value != uri) return null
        return runCatching { player.currentPosition to player.duration }.getOrNull()?.takeIf { it.second > 0 }
    }

    fun stopAudio() {
        val player = mediaPlayer
        mediaPlayer = null
        pendingAudioUri = null
        player?.release()
        _currentPlayingUri.value = null
    }

    internal suspend fun mediaDuration(context: Context, uri: String): Long = withContext(Dispatchers.IO) {
        durationCache[uri]?.let { return@withContext it }
        val duration = runCatching {
            val reader = android.media.MediaMetadataRetriever()
            try {
                reader.setDataSource(context, Uri.parse(uri))
                reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                reader.release()
            }
        }.getOrDefault(0L)
        if (duration > 0) durationCache[uri] = duration
        duration
    }

    override fun onCleared() {
        super.onCleared()
        stopAudio()
    }
    fun getAllMediaUris(context: Context): List<String> {
        val msgs = allMessages.value ?: return emptyList()
        val uris = mutableListOf<String>()
        msgs.forEach { msg ->
            // Images
            msg.effectivePhotos?.forEach { photo ->
                resolveMediaUri(photo.effectiveUri)?.let { uris.add(it) }
            }
            msg.gifs?.forEach { gif ->
                resolveMediaUri(gif.effectiveUri)?.let { uris.add(it) }
            }
            msg.sticker?.let { sticker ->
                resolveMediaUri(sticker.effectiveUri)?.let { uris.add(it) }
            }
            // Videos (as items in the gallery, we can support them if we want, 
            // but usually a swipe gallery is for images. Let's start with images + gifs)
        }
        return uris.distinct()
    }

    private var instagramThread: Uri? = null
    private var instagramMedia: InstagramMediaIndex<Uri>? = null
    private var instagramRelinkedMedia: InstagramMediaIndex<Uri>? = null
    private var instagramLoad: Job? = null
    internal val instagramUnreadableParts = MutableLiveData(0)
    internal val isInstagramArchive get() = instagramThread != null

    private fun starPrefs(context: Context) =
        context.getSharedPreferences(if (isInstagramArchive) "instagram_archive_stars" else "starred_messages", 0)

    private fun starKey() = instagramThread?.let(::instagramThreadKey) ?: "timestamps"

    fun loadStarred(context: Context) {
        val prefs = starPrefs(context)
        val set = prefs.getStringSet(starKey(), emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        _starredTimestamps.value = set
        updateStarredMessagesList()
    }

    fun toggleStar(context: Context, timestamp: Long) {
        val prefs = starPrefs(context)
        val current = prefs.getStringSet(starKey(), mutableSetOf())?.toMutableSet() ?: mutableSetOf()
        val tsStr = timestamp.toString()
        if (current.contains(tsStr)) {
            current.remove(tsStr)
        } else {
            current.add(tsStr)
        }
        prefs.edit().putStringSet(starKey(), current).apply()
        _starredTimestamps.value = current.mapNotNull { it.toLongOrNull() }.toSet()
        updateStarredMessagesList()
    }

    private fun updateStarredMessagesList() {
        val all = _allMessages.value ?: return
        val starredSet = _starredTimestamps.value ?: emptySet()
        val baseFolder = _baseFolderUri.value ?: ""
        
        val filtered = all.filter { msg -> starredSet.contains(msg.effectiveTimestamp) }
            .map { Pair(it, baseFolder) }
        _starredMessages.postValue(filtered)
    }

    // ---------------------------------

    val mediaMap = mutableMapOf<String, String>()

    fun loadFromFolder(context: Context, folderUri: Uri) {
        // Scan for any json file (legacy single-folder mode)
        loadConversation(context, null, folderUri)
    }

    fun loadConversation(context: Context, fileUri: Uri?, folderUri: Uri) {
        _loadingState.value = LoadingState.LOADING
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val entries = if (android.provider.DocumentsContract.isTreeUri(folderUri)) {
                        context.archiveChildren(folderUri)
                    } else emptyList()
                    val jsonUri = fileUri ?: entries.firstOrNull {
                        !it.isDirectory && it.name.endsWith(".json")
                    }?.uri ?: throw Exception("No .json file found in selected folder.")

                    val input = context.contentResolver.openInputStream(jsonUri)
                        ?: throw Exception("Cannot read conversation file")
                    val conversation = input.bufferedReader().use {
                        Gson().fromJson(it, Conversation::class.java)
                    }
                        ?: throw Exception("Failed to parse message.json")

                    val sorted = conversation.messages.sortedBy { it.effectiveTimestamp }

                    buildMediaMap(context, entries)

                    publishConversation(context, folderUri, conversation, sorted)

                } catch (e: JsonSyntaxException) {
                    withContext(Dispatchers.Main) {
                        _errorMessage.value = "Invalid JSON format: ${e.message}"
                        _loadingState.value = LoadingState.ERROR
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        _errorMessage.value = e.message ?: "Unknown error occurred"
                        _loadingState.value = LoadingState.ERROR
                    }
                }
            }
        }
    }

    internal fun loadInstagramConversation(context: Context, folder: Uri?, title: String, relinked: Uri?) {
        instagramLoad?.cancel()
        instagramThread = folder
        _loadingState.value = LoadingState.LOADING
        val appContext = context.applicationContext
        instagramLoad = viewModelScope.launch {
            try {
                requireNotNull(folder)
                withContext(Dispatchers.IO) {
                    val documents = InstagramArchiveDocuments(appContext)
                    val result = documents.read(documents.openThread(folder, title)) { ensureActive() }
                    val archive = checkNotNull(result.archive)
                    instagramMedia = if (archive.messages.any { it.getAllMediaItems().isNotEmpty() })
                        documents.mediaIndex(folder) { ensureActive() } else null
                    instagramRelinkedMedia = relinked?.let { documents.mediaIndex(it) { ensureActive() } }
                    mp4TypeCache.clear()
                    val participants = (archive.participants.asSequence() + archive.messages.asSequence().map(Message::effectiveSenderName))
                        .filter(String::isNotBlank).distinct().map(::Participant).toList()
                    val conversation = Conversation(
                        participantsRaw = Gson().toJsonTree(participants).asJsonArray,
                        messages = archive.messages,
                        title = archive.title ?: title
                    )
                    withContext(Dispatchers.Main) { instagramUnreadableParts.value = result.unreadableParts.size }
                    publishConversation(appContext, folder, conversation, archive.messages)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _errorMessage.value = appContext.getString(R.string.instagram_unreadable_conversation)
                _loadingState.value = LoadingState.ERROR
            }
        }
    }

    private suspend fun publishConversation(
        context: Context,
        folderUri: Uri,
        conversation: Conversation,
        sorted: List<Message>
    ) {
        if (isInstagramArchive) {
            // Instagram identifies the attachment kind explicitly, including MP4 voice notes.
            for (message in sorted) {
                for (item in message.effectiveAudioFiles.orEmpty()) {
                    if (item.effectiveUri.endsWith(".mp4", true)) {
                        resolveMediaUri(item.effectiveUri)?.let { mp4TypeCache[it] = false }
                    }
                }
            }
        }

        // Detect mp4 types (video vs voice) using MediaMetadataRetriever
        val allMp4Uris = sorted.flatMap { msg ->
            msg.media?.filter { it.effectiveUri.lowercase().endsWith(".mp4") }
                ?.mapNotNull { resolveMediaUri(it.effectiveUri) } ?: emptyList()
        }.distinct()

        // Saved answers first; the rest are read from their track headers, a few at a time.
        val saved = context.getSharedPreferences(MP4_KINDS, Context.MODE_PRIVATE)
        fun key(uri: String) = mediaStamps[uri]?.let { "$uri|$it" }
        val unknown = allMp4Uris.filter { uri ->
            val stored = key(uri)?.let { if (saved.contains(it)) saved.getBoolean(it, true) else null }
            if (stored != null) mp4TypeCache[uri] = stored
            stored == null
        }
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        val detected = kotlinx.coroutines.coroutineScope {
            unknown.map { uri ->
                async(Dispatchers.IO) { gate.withPermit { uri to isVideoMp4(context, uri) } }
            }.awaitAll()
        }
        if (detected.isNotEmpty()) {
            val edit = saved.edit()
            detected.forEach { (uri, video) ->
                mp4TypeCache[uri] = video
                key(uri)?.let { edit.putBoolean(it, video) }
            }
            edit.apply()
        }

        // Build voice/video lists including mp4s
        val voice = mutableListOf<Pair<Message, String>>()
        val video = mutableListOf<Pair<Message, String>>()

        sorted.forEach { msg ->
            val mp4s = msg.media?.filter { it.effectiveUri.lowercase().endsWith(".mp4") } ?: emptyList()
            mp4s.forEach { item ->
                val resolved = resolveMediaUri(item.effectiveUri)
                if (resolved != null) {
                    if (mp4TypeCache[resolved] == true) video.add(Pair(msg, folderUri.toString()))
                    else voice.add(Pair(msg, folderUri.toString()))
                }
            }
            // Non-mp4 audio
            if (!msg.effectiveAudio.isNullOrEmpty()) voice.add(Pair(msg, folderUri.toString()))
            // Non-mp4 video
            if (!msg.effectiveVideos.isNullOrEmpty()) video.add(Pair(msg, folderUri.toString()))
        }

        val images = sorted.filter {
            !it.effectivePhotos.isNullOrEmpty() || it.sticker != null
        }.map { Pair(it, folderUri.toString()) }

        // Link extraction (Simple regex for http/https)
        val urlRegex = Regex("(https?://[\\w\\d\\.#\\?&%\\-=/]+)")
        val links = sorted.filter { msg ->
            msg.textContent?.let { urlRegex.containsMatchIn(it) } == true
        }.map { Pair(it, folderUri.toString()) }

        withContext(Dispatchers.Main) {
            _baseFolderUri.value = folderUri.toString()
            _conversation.value = conversation
            if (isInstagramArchive) instagramSharedMedia = InstagramSharedMedia(sorted)
            _allMessages.value = sorted
            _voiceMessages.value = voice
            _videoMessages.value = video
            _imageMessages.value = images
            _linkMessages.value = links
            if (isInstagramArchive) loadStarred(context)
            _loadingState.value = LoadingState.SUCCESS
        }
    }

    private fun buildMediaMap(context: Context, entries: List<ArchiveEntry>) {
        mediaMap.clear()
        mediaStamps.clear()
        fun stamp(file: ArchiveEntry) {
            if (file.size > 0 && file.modified > 0) mediaStamps[file.uri.toString()] = "${file.size}:${file.modified}"
        }
        entries.forEach { mediaMap[it.name] = it.uri.toString(); stamp(it) }
        val media = entries.firstOrNull { it.isDirectory && it.name == "media" } ?: return
        context.archiveChildren(media.uri, includeMetadata = true).forEach { file ->
            mediaMap[file.name] = file.uri.toString()
            mediaMap["media/${file.name}"] = file.uri.toString()
            stamp(file)
        }
    }

    /** Size and date of each media file, so a saved MP4 kind is reused only for the same file. */
    private val mediaStamps = mutableMapOf<String, String>()

    /** Video or voice note: track headers first, Android's extractor only when they cannot be read. */
    private fun isVideoMp4(context: Context, uri: String): Boolean =
        when (Mp4Kind.detect(context, Uri.parse(uri))) {
            Mp4Kind.Kind.VIDEO -> true
            Mp4Kind.Kind.SOUND -> false
            Mp4Kind.Kind.UNKNOWN -> try {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, Uri.parse(uri))
                    val width = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    (width?.toIntOrNull() ?: 0) > 0
                } finally {
                    retriever.release()
                }
            } catch (e: Exception) {
                true
            }
        }

    private companion object {
        const val MP4_KINDS = "mp4_kinds"
    }

    // Cache for mp4 type detection (video vs voice); saved across opens in MP4_KINDS.
    val mp4TypeCache = mutableMapOf<String, Boolean>()

    fun isMp4Video(resolvedUri: String): Boolean {
        return mp4TypeCache.getOrDefault(resolvedUri, true)
    }


    fun resolveMediaUri(rawUri: String): String? {
        if (isInstagramArchive) {
            val relink = { instagramRelinkedMedia?.resolve(rawUri) }
            val embedded = instagramMedia ?: return relink()?.toString()
            return embedded.resolve(rawUri, relink)?.toString()
        }
        val clean = rawUri.trimStart('.', '/')
        return mediaMap[clean] ?: mediaMap[clean.substringAfterLast('/')]
    }

    fun formatDate(timestampMs: Long): String {
        return SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(timestampMs))
    }

    fun formatTime(timestampMs: Long): String {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
    }
}
