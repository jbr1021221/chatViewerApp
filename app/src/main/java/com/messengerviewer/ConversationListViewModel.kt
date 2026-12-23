package com.messengerviewer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.messengerviewer.instagram.INSTAGRAM_CHAT_OWNERS
import com.messengerviewer.instagram.InstagramArchiveDocuments
import com.messengerviewer.instagram.InstagramPrefix
import com.messengerviewer.instagram.InstagramSection
import com.messengerviewer.instagram.InstagramSummary
import com.messengerviewer.instagram.inferInstagramOwner
import com.messengerviewer.instagram.instagramDisplayTitle
import com.messengerviewer.instagram.instagramThreadKey
import com.messengerviewer.instagram.resolveInstagramChatOwner
import kotlinx.coroutines.CancellationException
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

    internal val instagramAccountName = MutableLiveData<String?>(null)

    private var instagramLoad: Job? = null
    internal val instagramUnreadableParts = MutableLiveData<Map<InstagramSection, Int>>(emptyMap())

    private data class InstagramPreviewWork(
        val thread: InstagramArchiveDocuments.Thread,
        val key: String,
        val prefix: InstagramPrefix?,
        val cached: InstagramSummary?
    ) {
        val timestamp get() = cached?.preview?.timestamp ?: prefix?.latest?.timestamp ?: 0L

        fun row(owner: String?, saved: String?, summary: InstagramSummary? = cached): ConversationSummary? {
            if (summary == null && prefix == null) return null
            val preview = summary?.preview
            val participants = summary?.participants ?: prefix?.participants.orEmpty()
            val inferredOwner = owner?.takeIf { it in participants }
            val selectedOwner = resolveInstagramChatOwner(participants, saved, inferredOwner)
            val title = instagramDisplayTitle(preview?.title ?: prefix?.title, participants, selectedOwner, thread.fallbackTitle)
            return ConversationSummary(
                name = title,
                fileName = key,
                fileUri = thread.parts.first().uri,
                folderUri = thread.folder,
                messageCount = preview?.count ?: -1,
                lastMessage = preview?.text ?: prefix?.latest?.text ?: "...",
                lastTimestamp = preview?.timestamp ?: timestamp,
                participantInitial = title.firstOrNull()?.toString() ?: "?",
                instagramInferredOwner = inferredOwner,
                isInstagramRequest = thread.section == InstagramSection.REQUESTS,
                instagramUsername = com.messengerviewer.instagram.instagramUsername(thread.fallbackTitle),
                instagramPreview = if (summary != null) summary.latest else prefix?.latest,
                instagramPreviewFromOwner = selectedOwner != null &&
                    selectedOwner == (if (summary != null) summary.latest else prefix?.latest)?.sender
            )
        }
    }

    internal fun loadInstagramFolder(context: Context, folderUri: Uri) {
        val sameFolder = folderUri == _folderUri.value
        if (sameFolder && instagramLoad?.isActive == true) return
        instagramLoad?.cancel()
        val oldOrder = if (sameFolder) _conversations.value.orEmpty().mapIndexed { index, row ->
            row.fileName to index
        }.toMap() else emptyMap()
        if (!sameFolder) instagramAccountName.value = null
        if (oldOrder.isEmpty()) _state.value = ListLoadingState.LOADING
        _folderUri.value = folderUri
        val app = context.applicationContext
        instagramLoad = viewModelScope.launch {
            try {
                val documents = InstagramArchiveDocuments(app)
                val (ordered, owner) = withContext(Dispatchers.IO) {
                    val selection = documents.discover(folderUri) { ensureActive() }
                    val work = selection.threads.map { thread ->
                        ensureActive()
                        InstagramPreviewWork(thread, instagramThreadKey(thread.folder),
                            documents.prefix(thread) { ensureActive() }, documents.cachedSummary(thread))
                    }
                    val owner = if (selection.canInferOwner)
                        inferInstagramOwner(work.filter { it.thread.section == InstagramSection.INBOX }
                            .map { it.prefix?.participants.orEmpty() }) else null
                    work.sortedWith(compareBy<InstagramPreviewWork> { oldOrder[it.key] ?: Int.MAX_VALUE }
                        .thenByDescending { it.timestamp }) to owner
                }
                instagramAccountName.value = owner
                val savedOwners = app.getSharedPreferences(INSTAGRAM_CHAT_OWNERS, Context.MODE_PRIVATE)
                val rows = ordered.associateTo(linkedMapOf()) {
                    it.key to it.row(owner, savedOwners.getString(it.key, null))
                }
                fun publishRows() {
                    _conversations.value = rows.values.filterNotNull()
                    if (_conversations.value.orEmpty().isNotEmpty() && _state.value != ListLoadingState.SUCCESS) {
                        _state.value = ListLoadingState.SUCCESS
                    }
                }
                instagramUnreadableParts.value = emptyMap()
                publishRows()

                val unreadable = mutableMapOf<InstagramSection, Int>()
                ordered.filter { it.cached == null }.forEach { work ->
                    val result = withContext(Dispatchers.IO) {
                        documents.summary(work.thread) { ensureActive() }
                    }
                    val section = work.thread.section
                    unreadable[section] = (unreadable[section] ?: 0) + result.unreadableParts.size
                    rows[work.key] = result.archive?.let { work.row(owner, savedOwners.getString(work.key, null), it) }
                    instagramUnreadableParts.value = unreadable.toMap()
                    publishRows()
                }
                if (_conversations.value.orEmpty().isEmpty()) {
                    val totalUnreadable = unreadable.values.sum()
                    _errorMessage.value = if (totalUnreadable > 0)
                        app.resources.getQuantityString(R.plurals.instagram_unreadable_parts, totalUnreadable, totalUnreadable)
                    else app.getString(R.string.instagram_no_exports)
                    _state.value = ListLoadingState.ERROR
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _errorMessage.value = app.getString(R.string.instagram_no_exports)
                _state.value = ListLoadingState.ERROR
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
                        isMessengerArchiveFile(it.name, it.isDirectory)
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

    fun toggleArchive(context: Context, fileName: String, instagram: Boolean = false, requests: Boolean = false) {
        val prefs = archivePrefs(context, instagram)
        val key = archiveKey(instagram && requests)
        val archivedSet = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (!archivedSet.add(fileName)) archivedSet.remove(fileName)
        prefs.edit().putStringSet(key, archivedSet).apply()
        if (!instagram) _folderUri.value?.let { loadFolder(context, it) }
    }

    internal fun archiveKey(requests: Boolean) = if (requests) "archived_requests" else "archived_files"

    internal fun archivePrefs(context: Context, instagram: Boolean) =
        context.getSharedPreferences(if (instagram) "archived_instagram_chats" else "archived_chats", Context.MODE_PRIVATE)
}