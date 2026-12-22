package com.messengerviewer.instagram

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.messengerviewer.ArchiveEntry
import com.messengerviewer.ArchivePreview
import com.messengerviewer.SummaryCache
import com.messengerviewer.archiveChildren

/** Use the document identity so linking a different ancestor does not change per-chat preferences. */
internal fun instagramThreadKey(folder: Uri): String {
    val authority = folder.authority ?: return folder.toString()
    return try {
        val id = if (folder.pathSegments.getOrNull(2) == "document") DocumentsContract.getDocumentId(folder)
            else DocumentsContract.getTreeDocumentId(folder)
        DocumentsContract.buildDocumentUri(authority, id).toString()
    } catch (_: IllegalArgumentException) {
        folder.toString()
    }
}

internal class InstagramArchiveDocuments(private val context: Context) {
    internal data class Thread(val folder: Uri, val fallbackTitle: String, val parts: List<ArchiveEntry>)

    private companion object {
        val summaries = SummaryCache<InstagramPartPreview>()
    }

    /** Accept the export root, messages folder, inbox, or a single conversation folder. */
    fun findThreads(tree: Uri): List<Thread> {
        val entries = context.archiveChildren(tree, includeMetadata = true)
        val directParts = parts(entries)
        if (directParts.isNotEmpty()) {
            val name = runCatching {
                val id = if (DocumentsContract.isDocumentUri(context, tree)) DocumentsContract.getDocumentId(tree)
                    else DocumentsContract.getTreeDocumentId(tree)
                val document = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                DocumentFile.fromSingleUri(context, document)?.name
            }.getOrNull() ?: "Instagram"
            return listOf(Thread(tree, name, directParts))
        }

        val activity = entries.directory("your_instagram_activity")
        val activityEntries = if (activity == null) entries else context.archiveChildren(activity.uri)
        val messages = activityEntries.directory("messages")
        val messageEntries = if (messages == null) activityEntries else context.archiveChildren(messages.uri)
        val inbox = messageEntries.directory("inbox")
        val conversations = if (inbox == null) messageEntries else context.archiveChildren(inbox.uri)
        return conversations.filter { it.isDirectory }.mapNotNull { folder ->
            val files = parts(context.archiveChildren(folder.uri, includeMetadata = true))
            if (files.isEmpty()) null else Thread(folder.uri, folder.name, files)
        }
    }

    fun openThread(folder: Uri, fallbackTitle: String): Thread =
        Thread(folder, fallbackTitle, parts(context.archiveChildren(folder)))

    fun preview(thread: Thread): InstagramArchiveResult<ArchivePreview> {
        val result = summary(thread)
        return InstagramArchiveResult(result.archive?.preview, result.unreadableParts)
    }

    fun summary(thread: Thread): InstagramArchiveResult<InstagramSummary> {
        val files = thread.parts.associateBy { instagramPartNumber(it.name) }
        return readInstagramSummary(sources(thread), thread.fallbackTitle) { part ->
            summaries.read(checkNotNull(files[part.number])) { readInstagramPartPreview(part) }
        }
    }

    fun read(thread: Thread, checkActive: () -> Unit = {}): InstagramArchiveResult<InstagramConversation> =
        readInstagramConversation(sources(thread), checkActive)

    /** Index one granted conversation or attachment folder. Call on demand for media. */
    fun mediaIndex(folder: Uri, checkActive: () -> Unit = {}): InstagramMediaIndex<Uri> {
        val pending = ArrayDeque<Pair<Uri, String>>()
        pending.add(folder to "")
        val visited = mutableSetOf<Uri>()
        val files = mutableMapOf<String, Uri>()
        while (pending.isNotEmpty()) {
            checkActive()
            val (directory, prefix) = pending.removeFirst()
            if (!visited.add(directory)) continue
            for (entry in context.archiveChildren(directory)) {
                val path = prefix + entry.name
                if (entry.isDirectory) pending.add(entry.uri to "$path/")
                else files[path] = entry.uri
            }
        }
        return InstagramMediaIndex(files)
    }

    private fun sources(thread: Thread) = thread.parts.map { entry ->
        InstagramArchivePart(checkNotNull(instagramPartNumber(entry.name))) {
            context.contentResolver.openInputStream(entry.uri)?.bufferedReader(Charsets.UTF_8)
        }
    }

    private fun parts(entries: List<ArchiveEntry>) =
        entries.filter { !it.isDirectory && instagramPartNumber(it.name) != null }

    private fun List<ArchiveEntry>.directory(name: String) = firstOrNull { it.isDirectory && it.name == name }
}
