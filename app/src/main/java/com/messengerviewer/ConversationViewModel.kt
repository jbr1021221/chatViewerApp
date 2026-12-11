package com.messengerviewer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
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

    fun loadStarred(context: Context) {
        val prefs = context.getSharedPreferences("starred_messages", 0)
        val set = prefs.getStringSet("timestamps", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        _starredTimestamps.value = set
        updateStarredMessagesList()
    }

    fun toggleStar(context: Context, timestamp: Long) {
        val prefs = context.getSharedPreferences("starred_messages", 0)
        val current = prefs.getStringSet("timestamps", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
        val tsStr = timestamp.toString()
        if (current.contains(tsStr)) {
            current.remove(tsStr)
        } else {
            current.add(tsStr)
        }
        prefs.edit().putStringSet("timestamps", current).apply()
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
                    val docFolder = DocumentFile.fromTreeUri(context, folderUri)
                        ?: throw Exception("Could not access folder")

                    val jsonFile = if (fileUri != null) {
                        // Direct file URI provided from conversation list
                        DocumentFile.fromSingleUri(context, fileUri)
                            ?: throw Exception("Could not access conversation file")
                    } else {
                        // Legacy: scan folder for first json
                        docFolder.listFiles().firstOrNull { file ->
                            file.name?.let { name ->
                                name.endsWith(".json")
                            } == true
                        } ?: throw Exception("No .json file found in selected folder.")
                    }

                    buildMediaMap(context, docFolder)

                    val inputStream = context.contentResolver.openInputStream(jsonFile.uri)
                        ?: throw Exception("Cannot read conversation file")

                    val jsonText = BufferedReader(InputStreamReader(inputStream)).use { it.readText() }

                    val gson = Gson()
                    val conversation = gson.fromJson(jsonText, Conversation::class.java)
                        ?: throw Exception("Failed to parse message.json")

                    val sorted = conversation.messages.sortedBy { it.effectiveTimestamp }

                    // DEBUG
                    val withMedia = sorted.count { !it.media.isNullOrEmpty() }
                    val withPhotos = sorted.count { !it.effectivePhotos.isNullOrEmpty() }
                    val withVideos = sorted.count { !it.effectiveVideos.isNullOrEmpty() }
                    val withAudio = sorted.count { !it.effectiveAudio.isNullOrEmpty() }
                    android.util.Log.d("MEDIA2", "Raw media field msgs: $withMedia")
                    android.util.Log.d("MEDIA2", "Photos: $withPhotos, Videos: $withVideos, Audio: $withAudio")
                    sorted.firstOrNull { !it.media.isNullOrEmpty() }?.let { m ->
                        android.util.Log.d("MEDIA2", "First media msg type=${m.type} uri=${m.media?.firstOrNull()?.effectiveUri}")
                    }

                    // Detect mp4 types (video vs voice) using MediaMetadataRetriever
                    val allMp4Uris = sorted.flatMap { msg ->
                        msg.media?.filter { it.effectiveUri.lowercase().endsWith(".mp4") }
                            ?.mapNotNull { resolveMediaUri(it.effectiveUri) } ?: emptyList()
                    }.distinct()

                    allMp4Uris.forEach { uriStr ->
                        try {
                            val retriever = android.media.MediaMetadataRetriever()
                            retriever.setDataSource(context, android.net.Uri.parse(uriStr))
                            val width = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                            retriever.release()
                            mp4TypeCache[uriStr] = (width != null && (width.toIntOrNull() ?: 0) > 0)
                        } catch (e: Exception) {
                            mp4TypeCache[uriStr] = true
                        }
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

                    android.util.Log.d("MEDIA2", "Voice: ${voice.size}, Video: ${video.size}, Images: ${images.size}, Links: ${links.size}")

                    withContext(Dispatchers.Main) {
                        _baseFolderUri.value = folderUri.toString()
                        _conversation.value = conversation
                        _allMessages.value = sorted
                        _voiceMessages.value = voice
                        _videoMessages.value = video
                        _imageMessages.value = images
                        _linkMessages.value = links
                        _loadingState.value = LoadingState.SUCCESS
                    }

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

    private fun buildMediaMap(context: Context, folder: DocumentFile) {
        mediaMap.clear()
        folder.listFiles().forEach { file ->
            file.name?.let { name -> mediaMap[name] = file.uri.toString() }
        }
        folder.findFile("media")?.let { mediaFolder ->
            if (mediaFolder.isDirectory) {
                mediaFolder.listFiles().forEach { file ->
                    file.name?.let { name ->
                        mediaMap[name] = file.uri.toString()
                        mediaMap["media/$name"] = file.uri.toString()
                    }
                }
            }
        }
        android.util.Log.d("MEDIA", "Total files in mediaMap: ${mediaMap.size}")
        android.util.Log.d("MEDIA", "Sample keys: ${mediaMap.keys.take(5)}")
        android.util.Log.d("MEDIA", "media/ subfolder found: ${folder.findFile("media") != null}")
    }


    // Cache for mp4 type detection (video vs voice)
    val mp4TypeCache = mutableMapOf<String, Boolean>()

    fun isMp4Video(resolvedUri: String): Boolean {
        return mp4TypeCache.getOrDefault(resolvedUri, true)
    }

    fun detectMp4Types(context: android.content.Context) {
        val mp4Uris = mediaMap.values.filter { it.contains(".mp4", ignoreCase = true) }
        mp4Uris.forEach { uriStr ->
            try {
                val retriever = android.media.MediaMetadataRetriever()
                retriever.setDataSource(context, android.net.Uri.parse(uriStr))
                val width = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                retriever.release()
                mp4TypeCache[uriStr] = (width != null && width.toIntOrNull() ?: 0 > 0)
            } catch (e: Exception) {
                mp4TypeCache[uriStr] = true
            }
        }
    }

    fun resolveMediaUri(rawUri: String): String? {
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