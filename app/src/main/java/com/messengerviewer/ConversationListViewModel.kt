package com.messengerviewer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader

enum class ListLoadingState { IDLE, LOADING, SUCCESS, ERROR }

class ConversationListViewModel : ViewModel() {

    private val _state = MutableLiveData(ListLoadingState.IDLE)
    val state: LiveData<ListLoadingState> = _state

    private val _conversations = MutableLiveData<List<ConversationSummary>>()
    val conversations: LiveData<List<ConversationSummary>> = _conversations

    private val _errorMessage = MutableLiveData<String>()
    val errorMessage: LiveData<String> = _errorMessage

    private val _folderUri = MutableLiveData<Uri>()
    val folderUri: LiveData<Uri> = _folderUri

    fun loadFolder(context: Context, folderUri: Uri) {
        _state.value = ListLoadingState.LOADING
        _folderUri.value = folderUri

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val docFolder = DocumentFile.fromTreeUri(context, folderUri)
                        ?: throw Exception("Could not access folder")

                    val jsonFiles = docFolder.listFiles().filter { file ->
                        file.isFile && file.name?.endsWith(".json") == true
                    }

                    if (jsonFiles.isEmpty()) {
                        throw Exception("No .json conversation files found.\n\nMake sure to select the folder containing all conversation .json files.")
                    }

                    val summaries = mutableListOf<ConversationSummary>()
                    val gson = Gson()

                    jsonFiles.forEach { file ->
                        try {
                            val inputStream = context.contentResolver.openInputStream(file.uri) ?: return@forEach
                            val jsonText = BufferedReader(InputStreamReader(inputStream)).use { it.readText() }

                            // Fast parse — only read what we need
                            val root = JsonParser.parseString(jsonText).asJsonObject

                            val threadName = root.get("threadName")?.asString
                                ?: root.get("thread_name")?.asString
                                ?: file.name?.removeSuffix(".json")?.replace("_", " ") ?: "Unknown"

                            val messagesArray = root.getAsJsonArray("messages")
                            val count = messagesArray?.size() ?: 0

                            // Get last message preview
                            val lastMsg = messagesArray?.lastOrNull()?.let { el ->
                                val obj = el.asJsonObject
                                obj.get("text")?.asString
                                    ?: obj.get("content")?.asString
                                    ?: if (obj.getAsJsonArray("media")?.size() ?: 0 > 0) "📎 Media" else null
                                    ?: "..."
                            } ?: "..."

                            val lastTs = messagesArray?.lastOrNull()?.asJsonObject?.let { obj ->
                                obj.get("timestamp")?.asLong
                                    ?: obj.get("timestamp_ms")?.asLong
                                    ?: 0L
                            } ?: 0L

                            // Get initial from participants
                            val participants = root.getAsJsonArray("participants")
                            val firstParticipant = participants?.firstOrNull()?.let { el ->
                                if (el.isJsonObject) el.asJsonObject.get("name")?.asString
                                else el.asString
                            } ?: threadName

                            val initial = firstParticipant.firstOrNull()?.toString() ?: "?"

                            // Clean display name: remove trailing _49 style numbers
                            val displayName = threadName.replace(Regex("_\\d+$"), "").replace("_", " ")

                            summaries.add(ConversationSummary(
                                name = displayName,
                                fileName = file.name ?: "",
                                fileUri = file.uri,
                                folderUri = folderUri,
                                messageCount = count,
                                lastMessage = lastMsg.take(80),
                                lastTimestamp = lastTs,
                                participantInitial = initial
                            ))
                        } catch (e: Exception) {
                            android.util.Log.w("LIST", "Skip ${file.name}: ${e.message}")
                        }
                    }

                    // Sort by most recent message
                    val sorted = summaries.sortedByDescending { it.lastTimestamp }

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

    private fun parseJsonUri(context: Context, uri: Uri): ConversationSummary? {
        return try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return null
            val jsonText = BufferedReader(InputStreamReader(inputStream)).use { it.readText() }
            val root = JsonParser.parseString(jsonText).asJsonObject

            val threadName = root.get("threadName")?.asString
                ?: root.get("thread_name")?.asString
                ?: uri.lastPathSegment?.removeSuffix(".json")?.replace("_", " ") ?: "Unknown"

            val messagesArray = root.getAsJsonArray("messages")
            val count = messagesArray?.size() ?: 0

            val lastMsg = messagesArray?.lastOrNull()?.let { el ->
                val obj = el.asJsonObject
                obj.get("text")?.asString
                    ?: obj.get("content")?.asString
                    ?: if (obj.getAsJsonArray("media")?.size() ?: 0 > 0) "📎 Media" else null
                    ?: "..."
            } ?: "..."

            val lastTs = messagesArray?.lastOrNull()?.asJsonObject?.let { obj ->
                obj.get("timestamp")?.asLong ?: obj.get("timestamp_ms")?.asLong ?: 0L
            } ?: 0L

            val participants = root.getAsJsonArray("participants")
            val firstParticipant = participants?.firstOrNull()?.let { el ->
                if (el.isJsonObject) el.asJsonObject.get("name")?.asString else el.asString
            } ?: threadName
            val initial = firstParticipant.firstOrNull()?.toString() ?: "?"
            val displayName = threadName.replace(Regex("_\\d+$"), "").replace("_", " ")

            ConversationSummary(
                name = displayName,
                fileName = uri.lastPathSegment ?: "",
                fileUri = uri,
                folderUri = uri, // no tree access in fallback; media won't resolve
                messageCount = count,
                lastMessage = lastMsg.take(80),
                lastTimestamp = lastTs,
                participantInitial = initial
            )
        } catch (e: Exception) {
            android.util.Log.w("LIST", "Skip $uri: ${e.message}")
            null
        }
    }

    fun toggleArchive(context: Context, fileName: String) {
        val prefs = context.getSharedPreferences("archived_chats", Context.MODE_PRIVATE)
        val archivedSet = prefs.getStringSet("archived_files", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
        if (archivedSet.contains(fileName)) archivedSet.remove(fileName) else archivedSet.add(fileName)
        prefs.edit().putStringSet("archived_files", archivedSet).apply()
        _folderUri.value?.let { loadFolder(context, it) }
    }
}