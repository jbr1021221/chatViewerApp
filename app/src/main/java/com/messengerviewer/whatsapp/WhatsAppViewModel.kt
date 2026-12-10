package com.messengerviewer.whatsapp

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.messengerviewer.ListLoadingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStreamReader

class WhatsAppViewModel(app: Application) : AndroidViewModel(app) {

    private val _conversation = MutableLiveData<WhatsAppConversation?>()
    val conversation: LiveData<WhatsAppConversation?> = _conversation

    private val _chatItems = MutableLiveData<List<WhatsAppChatItem>>()
    val chatItems: LiveData<List<WhatsAppChatItem>> = _chatItems

    private val _loadingState = MutableLiveData<ListLoadingState>(ListLoadingState.IDLE)
    val loadingState: LiveData<ListLoadingState> = _loadingState

    private val _folderUri = MutableLiveData<Uri?>()
    val folderUri: LiveData<Uri?> = _folderUri

    private val _currentPlayingUri = MutableLiveData<String?>()
    val currentPlayingUri: LiveData<String?> = _currentPlayingUri

    private val _starredTimestamps = MutableLiveData<Set<Long>>(emptySet())
    val starredTimestamps: LiveData<Set<Long>> = _starredTimestamps

    private val _ownerName = MutableLiveData<String>("")
    val ownerName: LiveData<String> = _ownerName

    private var mediaPlayer: android.media.MediaPlayer? = null

    fun setOwnerName(name: String) {
        _ownerName.value = name
        rebuildChatItems()
    }

    fun loadConversation(context: Context, fileUri: Uri, folderUri: Uri?) {
        _folderUri.value = folderUri
        _loadingState.value = ListLoadingState.LOADING

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val inputStream = context.contentResolver.openInputStream(fileUri)
                        ?: throw Exception("Could not open file")
                    val reader = InputStreamReader(inputStream, Charsets.UTF_8)
                    val conv = WhatsAppParser.parse(reader, "")

                    withContext(Dispatchers.Main) {
                        _conversation.value = conv
                        rebuildChatItems()
                        _loadingState.value = ListLoadingState.SUCCESS
                    }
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
        val uriStr = uri.toString()
        if (_currentPlayingUri.value == uriStr) {
            stopAudio()
            return
        }
        stopAudio()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val player = android.media.MediaPlayer().apply {
                        setDataSource(getApplication<Application>(), uri)
                        setOnErrorListener { _, what, extra ->
                            android.util.Log.e("WA_VM", "MediaPlayer error what=$what extra=$extra uri=$uriStr")
                            viewModelScope.launch { stopAudio() }
                            true
                        }
                        setOnCompletionListener {
                            viewModelScope.launch { _currentPlayingUri.value = null }
                        }
                        prepare()
                        start()
                    }
                    withContext(Dispatchers.Main) {
                        mediaPlayer = player
                        _currentPlayingUri.value = uriStr
                    }
                } catch (e: Exception) {
                    android.util.Log.e("WA_VM", "Audio play error: uri=$uriStr", e)
                    withContext(Dispatchers.Main) { _currentPlayingUri.value = null }
                }
            }
        }
    }

    fun stopAudio() {
        try {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.stop()
        } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
        _currentPlayingUri.value = null
    }

    override fun onCleared() {
        super.onCleared()
        stopAudio()
    }

    /** Resolve a media file from the export folder by filename. */
    fun resolveMediaFile(context: Context, fileName: String): Uri? {
        if (fileName.isBlank()) return null
        val folder = _folderUri.value
        val folderStr = folder?.toString() ?: ""
        android.util.Log.d("WA_Media", "resolveMediaFile: fileName=$fileName folderUri=$folder")

        return try {
            when {
                folderStr.contains("/tree/") -> {
                    val dir = DocumentFile.fromTreeUri(context, folder!!)
                    if (dir == null) {
                        android.util.Log.w("WA_Media", "fromTreeUri returned null, falling back to MediaStore")
                        return resolveViaMediaStore(context, fileName)
                    }
                    val files = dir.listFiles()
                    android.util.Log.d("WA_Media", "Folder has ${files.size} files: ${files.take(10).mapNotNull { it.name }}")
                    val found = dir.findFile(fileName)?.uri
                        ?: files.firstOrNull { it.name.equals(fileName, ignoreCase = true) }?.uri
                    if (found != null) android.util.Log.d("WA_Media", "Found via DocumentFile: $found")
                    else android.util.Log.w("WA_Media", "'$fileName' not found in folder, trying MediaStore")
                    found ?: resolveViaMediaStore(context, fileName)
                }
                folderStr.startsWith("file://") || folderStr.startsWith("/") -> {
                    val path = if (folderStr.startsWith("file://"))
                        Uri.parse(folderStr).path ?: folderStr
                    else folderStr
                    val file = java.io.File(path, fileName)
                    android.util.Log.d("WA_Media", "file:// lookup: ${file.absolutePath} exists=${file.exists()}")
                    if (file.exists()) Uri.fromFile(file) else null
                }
                else -> {
                    android.util.Log.d("WA_Media", "No usable folder URI, trying MediaStore for $fileName")
                    resolveViaMediaStore(context, fileName)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("WA_Media", "resolveMediaFile failed for $fileName: ${e.message}")
            try { resolveViaMediaStore(context, fileName) } catch (_: Exception) { null }
        }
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
