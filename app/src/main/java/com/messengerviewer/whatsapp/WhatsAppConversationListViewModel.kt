package com.messengerviewer.whatsapp

import android.content.Context
import android.net.Uri
import com.messengerviewer.ArchiveEntry
import com.messengerviewer.SummaryCache
import com.messengerviewer.archiveChildren
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.messengerviewer.ListLoadingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class WhatsAppConversationListViewModel : ViewModel() {

    private companion object {
        val summaries = SummaryCache<WhatsAppConversationSummary>()
    }

    private val _state = MutableLiveData(ListLoadingState.IDLE)
    val state: LiveData<ListLoadingState> = _state

    private val _conversations = MutableLiveData<List<WhatsAppConversationSummary>>()
    val conversations: LiveData<List<WhatsAppConversationSummary>> = _conversations

    private val _errorMessage = MutableLiveData<String>()
    val errorMessage: LiveData<String> = _errorMessage

    // In-memory master list — avoids racy reads of LiveData.value across coroutines
    private val _allConversations = mutableListOf<WhatsAppConversationSummary>()

    private fun mergeAndPost(newSummaries: List<WhatsAppConversationSummary>) {
        synchronized(_allConversations) {
            newSummaries.forEach { new ->
                val existingIndex = _allConversations.indexOfFirst {
                    it.fileUri.toString() == new.fileUri.toString()
                }
                if (existingIndex >= 0) {
                    _allConversations[existingIndex] = new
                } else {
                    _allConversations.add(new)
                }
            }
            _conversations.postValue(
                _allConversations.sortedByDescending { it.lastTimestamp }
            )
        }
    }

    fun loadFolder(context: Context, folderUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.postValue(ListLoadingState.LOADING)
            try {
                val txtFiles = context.archiveChildren(folderUri, includeMetadata = true).filter {
                    !it.isDirectory && it.name.endsWith(".txt", ignoreCase = true)
                }

                if (txtFiles.isEmpty()) {
                    _errorMessage.postValue("No .txt WhatsApp export files found.")
                    _state.postValue(ListLoadingState.ERROR)
                    return@launch
                }

                val newSummaries = txtFiles.mapNotNull { txtFile ->
                    try {
                        summaries.read(txtFile) { readSummary(context, txtFile, folderUri) }
                    } catch (e: Exception) {
                        android.util.Log.w("WA_LIST", "Skip ${txtFile.name}: ${e.message}")
                        null
                    }
                }

                mergeAndPost(newSummaries)
                _state.postValue(ListLoadingState.SUCCESS)

            } catch (e: Exception) {
                _errorMessage.postValue("Error: ${e.message}")
                _state.postValue(ListLoadingState.ERROR)
            }
        }
    }

    fun loadFolderFromPath(context: Context, folderPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.postValue(ListLoadingState.LOADING)
            try {
                val dir = java.io.File(folderPath)

                android.util.Log.d("WA_Scan", "Scanning folder: ${dir.absolutePath}")
                android.util.Log.d("WA_Scan", "Dir exists: ${dir.exists()}")
                android.util.Log.d("WA_Scan", "Dir isDirectory: ${dir.isDirectory}")
                android.util.Log.d("WA_Scan", "Dir canRead: ${dir.canRead()}")

                if (!dir.exists() || !dir.isDirectory) {
                    _errorMessage.postValue("Folder not found: $folderPath")
                    _state.postValue(ListLoadingState.ERROR)
                    return@launch
                }

                val allFiles = dir.listFiles()
                android.util.Log.d("WA_Scan", "All files in folder: ${allFiles?.map { it.name }}")

                // Try File API first
                var txtFiles = allFiles
                    ?.filter { it.isFile && it.name.lowercase().endsWith(".txt") }
                    ?: emptyList()
                android.util.Log.d("WA_Scan", "File API found ${txtFiles.size} txt files")

                // Fallback to MediaStore if File API found nothing (Android 13+ scoped storage)
                if (txtFiles.isEmpty()) {
                    txtFiles = findTxtViaMediaStore(context, folderPath)
                    android.util.Log.d("WA_Scan", "MediaStore found ${txtFiles.size} txt files")
                }

                if (txtFiles.isEmpty()) {
                    _errorMessage.postValue(
                        "No .txt files found in:\n$folderPath\n\n" +
                        "Please grant 'All Files Access' permission in Settings, " +
                        "or try picking the parent folder instead."
                    )
                    _state.postValue(ListLoadingState.ERROR)
                    return@launch
                }

                val newSummaries = txtFiles.mapNotNull { txtFile ->
                    try {
                        val entry = ArchiveEntry(txtFile.name, Uri.fromFile(txtFile), false,
                            txtFile.length(), txtFile.lastModified())
                        summaries.read(entry) {
                            readSummary(context, entry, Uri.fromFile(dir), dir.absolutePath)
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("WA_Scan", "Failed to parse ${txtFile.name}: ${e.message}")
                        null
                    }
                }

                mergeAndPost(newSummaries)
                _state.postValue(ListLoadingState.SUCCESS)

            } catch (e: Exception) {
                android.util.Log.e("WA_Scan", "loadFolderFromPath error: ${e.message}")
                _errorMessage.postValue("Error reading folder: ${e.message}")
                _state.postValue(ListLoadingState.ERROR)
            }
        }
    }

    private fun findTxtViaMediaStore(context: Context, dirPath: String): List<java.io.File> {
        val results = mutableListOf<java.io.File>()
        try {
            val uri = android.provider.MediaStore.Files.getContentUri("external")
            val projection = arrayOf(android.provider.MediaStore.Files.FileColumns.DATA)
            val selection = "${android.provider.MediaStore.Files.FileColumns.DATA} LIKE ? " +
                            "AND ${android.provider.MediaStore.Files.FileColumns.DATA} NOT LIKE ?"
            val selArgs = arrayOf("$dirPath/%.txt", "$dirPath/%/%.txt")
            context.contentResolver.query(uri, projection, selection, selArgs, null)
                ?.use { cursor ->
                    val col = cursor.getColumnIndexOrThrow(
                        android.provider.MediaStore.Files.FileColumns.DATA)
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(col) ?: continue
                        val file = java.io.File(path)
                        if (file.exists()) results.add(file)
                    }
                }
        } catch (e: Exception) {
            android.util.Log.e("WA_Scan", "MediaStore fallback failed: ${e.message}")
        }
        return results
    }

    fun clearConversations() {
        synchronized(_allConversations) {
            _allConversations.clear()
            _conversations.postValue(emptyList())
            _state.postValue(ListLoadingState.IDLE)
        }
    }

    private fun readSummary(
        context: Context,
        file: ArchiveEntry,
        folder: Uri,
        folderPath: String = ""
    ): WhatsAppConversationSummary? {
        val stream = context.contentResolver.openInputStream(file.uri) ?: return null
        val conv = stream.reader().use { WhatsAppParser.parse(it, file.name) }
        val contactName = WhatsAppParser.extractContactName(file.name)
        val last = conv.messages.lastOrNull { !it.isSystem }
        return WhatsAppConversationSummary(
            contactName = contactName,
            ownerName = detectOwner(conv.participants, contactName),
            contactInitial = contactName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?",
            fileUri = file.uri,
            folderUri = folder,
            folderPath = folderPath,
            messageCount = conv.messages.count { !it.isSystem },
            lastMessage = buildPreview(last),
            lastTimestamp = last?.timestamp ?: 0L,
            participantNames = conv.participants
        )
    }

    private fun detectOwner(participants: List<String>, contactName: String): String =
        participants.firstOrNull { sender ->
            !sender.equals(contactName, ignoreCase = true) &&
            !contactName.contains(sender, ignoreCase = true) &&
            !sender.contains(contactName, ignoreCase = true)
        } ?: participants.firstOrNull { it != contactName } ?: ""

    private fun buildPreview(msg: WhatsAppMessage?): String = when {
        msg == null                                 -> ""
        msg.textContent != null                     -> msg.textContent!!.take(80)
        msg.mediaType == WhatsAppMediaType.AUDIO    -> "🎤 Voice message"
        msg.mediaType == WhatsAppMediaType.IMAGE    -> "📷 Photo"
        msg.mediaType == WhatsAppMediaType.VIDEO    -> "🎥 Video"
        msg.mediaType == WhatsAppMediaType.DOCUMENT -> "📄 Document"
        else                                        -> ""
    }
}
