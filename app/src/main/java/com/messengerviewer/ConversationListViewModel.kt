package com.messengerviewer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.messengerviewer.instagram.InstagramArchiveDocuments
import com.messengerviewer.instagram.instagramThreadKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ListLoadingState { IDLE, LOADING, SUCCESS, ERROR }

class ConversationListViewModel : ViewModel() {

    private companion object {
        val summaries = SummaryCache<ConversationSummary>()
    }

    private val _state = MutableLiveData(ListLoadingState.IDLE)
    val state: LiveData<ListLoadingState> = _state

    private val _conversations = MutableLiveData<List<ConversationSummary>>()
    val conversations: LiveData<List<ConversationSummary>> = _conversations

    private val _errorMessage = MutableLiveData<String>()
    val errorMessage: LiveData<String> = _errorMessage

    private val _folderUri = MutableLiveData<Uri>()
    val folderUri: LiveData<Uri> = _folderUri

    private var instagramLoad: Job? = null
    internal val instagramUnreadableParts = MutableLiveData(0)

    internal fun loadInstagramFolder(context: Context, folderUri: Uri) {
        instagramLoad?.cancel()
        _state.value = ListLoadingState.LOADING
        _folderUri.value = folderUri
        instagramLoad = viewModelScope.launch {
            val (rows, unreadable) = withContext(Dispatchers.IO) {
                val documents = InstagramArchiveDocuments(context.applicationContext)
                var unreadable = 0
                val rows = documents.findThreads(folderUri).mapNotNull { thread ->
                    ensureActive()
                    val result = documents.preview(thread)
                    unreadable += result.unreadableParts.size
                    result.archive?.let { preview ->
                        ConversationSummary(
                            name = preview.title,
                            fileName = instagramThreadKey(thread.folder),
                            fileUri = thread.parts.first().uri,
                            folderUri = thread.folder,
                            messageCount = preview.count,
                            lastMessage = preview.text,
                            lastTimestamp = preview.timestamp,
                            participantInitial = preview.initial
                        )
                    }
                }.sortedByDescending { it.lastTimestamp }
                rows to unreadable
            }
            _conversations.value = rows
            instagramUnreadableParts.value = unreadable
            if (rows.isEmpty()) {
                _errorMessage.value = if (unreadable > 0)
                    context.resources.getQuantityString(R.plurals.instagram_unreadable_parts, unreadable, unreadable)
                else context.getString(R.string.instagram_no_exports)
                _state.value = ListLoadingState.ERROR
            } else {
                _state.value = ListLoadingState.SUCCESS
            }
        }
    }

    fun loadFolder(context: Context, folderUri: Uri) {
        _state.value = ListLoadingState.LOADING
        _folderUri.value = folderUri

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val jsonFiles = context.archiveChildren(folderUri, includeMetadata = true).filter {
                        !it.isDirectory && it.name.endsWith(".json")
                    }

                    if (jsonFiles.isEmpty()) {
                        throw Exception("No .json conversation files found.\n\nMake sure to select the folder containing all conversation .json files.")
                    }

                    val sorted = jsonFiles.mapNotNull { file ->
                        summaries.read(file) { parseJsonUri(context, file.uri, folderUri, file.name) }
                    }.sortedByDescending { it.lastTimestamp }

                    withContext(Dispatchers.Main) {
                        _conversations.value = sorted
                        _state.value = ListLoadingState.SUCCESS
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        _errorMessage.value = e.message ?: "Unknown error"
                        _state.value = ListLoadingState.ERROR
                    }
                }
            }
        }
    }

    /** Fallback for devices without OPEN_DOCUMENT_TREE: process individual file URIs directly. */
    fun loadFiles(context: Context, uris: List<Uri>) {
        _state.value = ListLoadingState.LOADING

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val summaries = uris.mapNotNull { uri ->
                        parseJsonUri(context, uri)
                    }.sortedByDescending { it.lastTimestamp }

                    withContext(Dispatchers.Main) {
                        _conversations.value = summaries
                        _state.value = ListLoadingState.SUCCESS
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        _errorMessage.value = e.message ?: "Failed to load files"
                        _state.value = ListLoadingState.ERROR
                    }
                }
            }
        }
    }

    private fun parseJsonUri(
        context: Context,
        uri: Uri,
        folder: Uri = uri,
        fileName: String = uri.lastPathSegment.orEmpty()
    ): ConversationSummary? {
        return try {
            val fallback = fileName.ifEmpty { "Unknown" }.removeSuffix(".json").replace("_", " ")
            val preview = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                readPreview(it, fallback)
            } ?: return null
            ConversationSummary(
                name = preview.title.replace(Regex("_\\d+$"), "").replace("_", " "),
                fileName = fileName,
                fileUri = uri,
                folderUri = folder,
                messageCount = preview.count,
                lastMessage = preview.text,
                lastTimestamp = preview.timestamp,
                participantInitial = preview.initial
            )
        } catch (e: Exception) {
            android.util.Log.w("LIST", "Skip $uri: ${e.message}")
            null
        }
    }

    fun toggleArchive(context: Context, fileName: String, instagram: Boolean = false) {
        val prefs = archivePrefs(context, instagram)
        val archivedSet = prefs.getStringSet("archived_files", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
        if (archivedSet.contains(fileName)) archivedSet.remove(fileName) else archivedSet.add(fileName)
        prefs.edit().putStringSet("archived_files", archivedSet).apply()
        if (!instagram) _folderUri.value?.let { loadFolder(context, it) }
    }

    internal fun archivePrefs(context: Context, instagram: Boolean) =
        context.getSharedPreferences(if (instagram) "archived_instagram_chats" else "archived_chats", Context.MODE_PRIVATE)
}