package com.messengerviewer.unified

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.messengerviewer.Conversation
import com.messengerviewer.whatsapp.WhatsAppMediaType
import com.messengerviewer.whatsapp.WhatsAppParser
import kotlinx.coroutines.Dispatchers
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

    fun loadProfile(context: Context, profile: PersonProfile) {
        currentProfile.postValue(profile)
        viewModelScope.launch(Dispatchers.IO) {
            loadingState.postValue(UnifiedLoadingState.LOADING)
            val messages = mutableListOf<UnifiedMessage>()

            profile.whatsappFileUri?.let { uriStr ->
                try {
                    val parsed = context.contentResolver.openInputStream(Uri.parse(uriStr))
                        ?.use { WhatsAppParser.parse(it.reader(), "") }
                    if (parsed == null) {
                        Log.w(TAG, "WhatsApp chat file could not be opened. Ask user to reselect it.")
                        return@let
                    }
                    val nonSystem = parsed.messages.filter { !it.isSystem }
                    val ownerName = detectWaOwner(nonSystem.map { it.senderName }, profile.displayName)

                    val mediaFolderDoc = profile.whatsappMediaFolderUri?.let {
                        treeDocument(context, it, "WhatsApp media folder")
                    }
                    val chatFolderDoc = profile.whatsappFolderUri?.let {
                        treeDocument(context, it, "WhatsApp chat folder")
                    }

                    nonSystem.forEach { msg ->
                        val mediaType = msg.mediaType.toUnified()
                        val resolvedUri = resolveMedia(
                            context = context,
                            fileName = msg.mediaFileName,
                            rawUri = null,
                            primaryFolder = mediaFolderDoc,
                            fallbackFolder = chatFolderDoc,
                            sourceLabel = "WhatsApp"
                        )

                        messages.add(UnifiedMessage(
                            platform = ChatPlatform.WHATSAPP,
                            timestamp = msg.timestamp,
                            senderName = msg.senderName,
                            isSent = !msg.senderName.equals(ownerName, ignoreCase = true),
                            textContent = msg.textContent,
                            mediaType = mediaType,
                            mediaFileName = msg.mediaFileName,
                            mediaUri = resolvedUri
                        ))
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "WhatsApp load failed: ${e.message}", e)
                }
            }

            profile.messengerFileUri?.let { uriStr ->
                try {
                    val conversation = context.contentResolver.openInputStream(Uri.parse(uriStr))
                        ?.use { Gson().fromJson(it.reader(), Conversation::class.java) }
                    if (conversation == null) {
                        Log.w(TAG, "Messenger chat file could not be opened. Ask user to reselect it.")
                        return@let
                    }
                    val myName = conversation.participants.lastOrNull()?.name ?: ""

                    val msgrMediaFolderDoc = profile.messengerMediaFolderUri?.let {
                        treeDocument(context, it, "Messenger media folder")
                    }
                    val msgrChatFolderDoc = profile.messengerFolderUri?.let {
                        treeDocument(context, it, "Messenger chat folder")
                    }

                    conversation.messages.forEach { msg ->
                        val audioUri = msg.effectiveAudio?.firstOrNull()?.effectiveUri
                        val imageUri = msg.effectivePhotos?.firstOrNull()?.effectiveUri
                            ?: msg.gifs?.firstOrNull()?.effectiveUri
                            ?: msg.sticker?.effectiveUri
                        val videoUri = msg.effectiveVideos?.firstOrNull()?.effectiveUri
                            ?: msg.allMp4Items?.firstOrNull()?.effectiveUri
                        val fileUri = msg.files?.firstOrNull()?.effectiveUri

                        val mediaType = when {
                            !msg.effectiveAudio.isNullOrEmpty() -> UnifiedMediaType.AUDIO
                            !msg.effectivePhotos.isNullOrEmpty() || !msg.gifs.isNullOrEmpty() || msg.sticker != null ->
                                UnifiedMediaType.IMAGE
                            !msg.effectiveVideos.isNullOrEmpty() || !msg.allMp4Items.isNullOrEmpty() ->
                                UnifiedMediaType.VIDEO
                            !msg.files.isNullOrEmpty() -> UnifiedMediaType.FILE
                            else -> UnifiedMediaType.NONE
                        }
                        val rawUri = audioUri ?: imageUri ?: videoUri ?: fileUri
                        val fileName = fileNameFrom(rawUri)

                        val resolvedUri = resolveMedia(
                            context = context,
                            fileName = fileName,
                            rawUri = rawUri,
                            primaryFolder = msgrMediaFolderDoc,
                            fallbackFolder = msgrChatFolderDoc,
                            sourceLabel = "Messenger"
                        )

                        messages.add(UnifiedMessage(
                            platform = ChatPlatform.MESSENGER,
                            timestamp = msg.effectiveTimestamp,
                            senderName = msg.effectiveSenderName,
                            isSent = !msg.effectiveSenderName.equals(myName, ignoreCase = true),
                            textContent = msg.textContent,
                            mediaType = mediaType,
                            mediaFileName = fileName,
                            mediaUri = resolvedUri,
                            reply = msg.repliedTo,
                            reactions = msg.reactions.orEmpty().map { it.reaction }
                        ))
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Messenger load failed: ${e.message}", e)
                }
            }

            messages.sortBy { it.timestamp }
            allMessages.postValue(messages)
            applyFilters(messages, activePlatformFilter.value, searchQuery)
            loadingState.postValue(UnifiedLoadingState.SUCCESS)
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
                android.util.Log.e("Unified_Audio", "Play failed: ${e.message}")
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

    private fun detectWaOwner(senders: List<String>, contactName: String): String {
        return senders
            .groupBy { it }
            .mapValues { it.value.size }
            .filter { !it.key.equals(contactName, ignoreCase = true) }
            .maxByOrNull { it.value }?.key ?: ""
    }

    private fun treeDocument(context: Context, uriStr: String, label: String): DocumentFile? {
        return try {
            DocumentFile.fromTreeUri(context, Uri.parse(uriStr)).also {
                if (it == null || !it.canRead()) {
                    Log.w(TAG, "$label is not readable. User may need to reselect it.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "$label could not be opened: ${e.message}")
            null
        }
    }

    private fun resolveMedia(
        context: Context,
        fileName: String?,
        rawUri: String?,
        primaryFolder: DocumentFile?,
        fallbackFolder: DocumentFile?,
        sourceLabel: String
    ): String? {
        val candidates = listOfNotNull(fileName, fileNameFrom(rawUri)).distinct()
        for (candidate in candidates) {
            val found = primaryFolder?.let { findInFolder(it, candidate) }
                ?: fallbackFolder?.let { findInFolder(it, candidate) }
            if (found != null) return found.uri.toString()
        }

        usableRawUri(context, rawUri)?.let { return it }

        if (fileName != null || rawUri != null) {
            Log.w(TAG, "$sourceLabel media could not be resolved. fileName=$fileName rawUri=$rawUri")
        }
        return null
    }

    private fun findInFolder(dir: DocumentFile, fileName: String, maxDepth: Int = 3): DocumentFile? {
        val wanted = normalizeFileName(fileName)

        fun walk(folder: DocumentFile, depth: Int): DocumentFile? {
            if (depth < 0) return null
            val children = try {
                folder.listFiles()
            } catch (e: Exception) {
                Log.w(TAG, "Cannot list folder ${folder.uri}: ${e.message}")
                return null
            }

            for (child in children) {
                val childName = child.name ?: continue
                if (normalizeFileName(childName) == wanted) return child
            }
            for (child in children) {
                if (child.isDirectory) {
                    walk(child, depth - 1)?.let { return it }
                }
            }
            return null
        }

        return walk(dir, maxDepth)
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
