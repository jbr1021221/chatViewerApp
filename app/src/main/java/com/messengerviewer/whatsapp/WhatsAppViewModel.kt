package com.messengerviewer.whatsapp

import android.app.Application
import com.messengerviewer.cycleVoiceSpeed
import com.messengerviewer.readVoiceSpeed
import android.content.Context
import android.net.Uri
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.widget.Toast
import com.messengerviewer.archiveChildren
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.messengerviewer.ListLoadingState
import com.messengerviewer.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStreamReader
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class WhatsAppViewModel(app: Application) : AndroidViewModel(app) {

    private val _conversation = MutableLiveData<WhatsAppConversation?>()
    val conversation: LiveData<WhatsAppConversation?> = _conversation

    private val _chatItems = MutableLiveData<List<WhatsAppChatItem>>()
    val chatItems: LiveData<List<WhatsAppChatItem>> = _chatItems

    private val _loadingState = MutableLiveData<ListLoadingState>(ListLoadingState.IDLE)
    val loadingState: LiveData<ListLoadingState> = _loadingState

    private val _folderUri = MutableLiveData<Uri?>()
    val folderUri: LiveData<Uri?> = _folderUri

    internal data class Playback(
        val uri: Uri,
        val position: Int = 0,
        val duration: Int = 0,
        val playing: Boolean = false,
        val preparing: Boolean = false,
        val speed: Float = 1f
    )

    private val _playback = MutableLiveData<Playback?>()
    internal val playback: LiveData<Playback?> = _playback
    private val completed = mutableSetOf<Uri>()
    private val durations = ConcurrentHashMap<Uri, Int>()
    private var ticker: Job? = null
    private var attachmentIndex: Map<String, Uri> = emptyMap()

    private val _missingAttachments = MutableLiveData(0)
    internal val missingAttachments: LiveData<Int> = _missingAttachments

    private val _starredTimestamps = MutableLiveData<Set<Long>>(emptySet())
    val starredTimestamps: LiveData<Set<Long>> = _starredTimestamps

    private val _ownerName = MutableLiveData<String>("")
    val ownerName: LiveData<String> = _ownerName

    private var mediaPlayer: MediaPlayer? = null
    private var loadJob: Job? = null

    fun setOwnerName(name: String) {
        _ownerName.value = name
        rebuildChatItems()
    }

    fun loadConversation(context: Context, fileUri: Uri, folderUri: Uri?) {
        stopAudio()
        _folderUri.value = folderUri
        attachmentIndex = emptyMap()
        _missingAttachments.value = 0
        _loadingState.value = ListLoadingState.LOADING
        loadJob?.cancel()

        loadJob = viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val inputStream = context.contentResolver.openInputStream(fileUri)
                        ?: throw Exception("Could not open file")
                    val conv = InputStreamReader(inputStream, Charsets.UTF_8).use { WhatsAppParser.parse(it) }
                    check(conv.messages.isNotEmpty()) { "No WhatsApp messages parsed" }
                    val mediaNames = conv.messages.mapNotNull { it.mediaFileName }.distinct()
                    val files = if (mediaNames.isEmpty()) mutableMapOf() else
                        runCatching { indexFolder(context, folderUri) }.getOrDefault(emptyMap()).toMutableMap()
                    val missing = mediaNames.count { name ->
                        val key = name.lowercase(Locale.ROOT)
                        if (key in files) return@count false
                        if (folderUri != null) return@count true
                        val uri = runCatching { resolveViaMediaStore(context, name) }.getOrNull()
                        if (uri != null) files[key] = uri
                        uri == null
                    }

                    withContext(Dispatchers.Main) {
                        attachmentIndex = files
                        _missingAttachments.value = missing
                        _conversation.value = conv
                        rebuildChatItems()
                        _loadingState.value = ListLoadingState.SUCCESS
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        _loadingState.value = ListLoadingState.ERROR
                        android.util.Log.e("WA_VM", "Load error", e)
                    }
                }
            }
        }
    }

    private fun rebuildChatItems() {
        val conv = _conversation.value ?: return
        _chatItems.value = WhatsAppParser.buildChatItems(conv.messages, _ownerName.value ?: "")
    }

    fun toggleStar(timestamp: Long) {
        val current = _starredTimestamps.value?.toMutableSet() ?: mutableSetOf()
        if (current.contains(timestamp)) current.remove(timestamp) else current.add(timestamp)
        _starredTimestamps.value = current
    }

    fun playAudio(uri: Uri) {
        val current = _playback.value
        val currentPlayer = mediaPlayer
        if (current?.uri == uri && currentPlayer != null) {
            if (current.preparing) return
            if (current.playing) {
                currentPlayer.pause()
                ticker?.cancel()
                publishPlayback(currentPlayer, uri)
            } else {
                currentPlayer.start()
                followPlayback(currentPlayer, uri)
            }
            return
        }

        stopAudio()
        val player = MediaPlayer()
        mediaPlayer = player
        _playback.value = Playback(uri, preparing = true)
        try {
            player.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            player.setDataSource(getApplication<Application>(), uri)
            player.setOnPreparedListener {
                if (mediaPlayer === it) {
                    it.start()
                    followPlayback(it, uri)
                }
            }
            player.setOnCompletionListener {
                if (mediaPlayer === it) {
                    completed.add(uri)
                    stopAudio()
                }
            }
            player.setOnErrorListener { _, _, _ ->
                if (mediaPlayer === player) showPlaybackError()
                true
            }
            player.prepareAsync()
        } catch (_: Exception) {
            showPlaybackError()
        }
    }

    private fun followPlayback(player: MediaPlayer, uri: Uri) {
        ticker?.cancel()
        publishPlayback(player, uri)
        ticker = viewModelScope.launch {
            while (player === mediaPlayer && player.isPlaying) {
                delay(120)
                if (player === mediaPlayer) publishPlayback(player, uri)
            }
        }
    }

    private fun publishPlayback(player: MediaPlayer, uri: Uri) {
        val duration = player.duration.coerceAtLeast(0)
        if (duration > 0) durations[uri] = duration
        _playback.value = Playback(uri, player.currentPosition.coerceAtLeast(0), duration, player.isPlaying,
            speed = player.readVoiceSpeed())
    }

    internal fun cycleWhatsAppVoiceSpeed() {
        val player = mediaPlayer ?: return
        val state = _playback.value ?: return
        if (!state.playing) return
        player.cycleVoiceSpeed()
        publishPlayback(player, state.uri)
    }

    private fun showPlaybackError() {
        stopAudio()
        val app = getApplication<Application>()
        Toast.makeText(app, R.string.whatsapp_voice_load_error, Toast.LENGTH_SHORT).show()
    }

    internal fun hasPlayed(uri: Uri) = uri in completed

    internal suspend fun voiceDuration(uri: Uri): Int = withContext(Dispatchers.IO) {
        durations[uri]?.let { return@withContext it }
        val duration = runCatching {
            val metadata = MediaMetadataRetriever()
            try {
                metadata.setDataSource(getApplication<Application>(), uri)
                metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
            } finally {
                metadata.release()
            }
        }.getOrDefault(0)
        if (duration > 0) durations[uri] = duration
        duration
    }

    fun stopAudio() {
        ticker?.cancel()
        ticker = null
        val player = mediaPlayer
        mediaPlayer = null
        player?.release()
        _playback.value = null
    }

    override fun onCleared() {
        stopAudio()
        super.onCleared()
    }

    fun resolveMediaFile(fileName: String): Uri? = attachmentIndex[fileName.lowercase(Locale.ROOT)]

    private fun indexFolder(context: Context, folder: Uri?): Map<String, Uri> {
        if (folder == null) return emptyMap()
        val files = when (folder.scheme) {
            "content" -> context.archiveChildren(folder).asSequence()
                .filterNot { it.isDirectory }.map { it.name to it.uri }
            "file", null -> folder.path?.let { java.io.File(it).listFiles().orEmpty() }.orEmpty().asSequence()
                .filter { it.isFile }.map { it.name to Uri.fromFile(it) }
            else -> emptySequence()
        }
        return files.associate { (name, uri) -> name.lowercase(Locale.ROOT) to uri }
    }

    private fun resolveViaMediaStore(context: Context, fileName: String): Uri? {
        val selection = "${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val args = arrayOf(fileName)
        val idCol = arrayOf(android.provider.MediaStore.MediaColumns._ID)

        for (base in listOf(
            android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )) {
            context.contentResolver.query(base, idCol, selection, args, null)?.use { c ->
                if (c.moveToFirst()) {
                    return android.content.ContentUris.withAppendedId(base, c.getLong(0))
                }
            }
        }
        return null
    }
}
