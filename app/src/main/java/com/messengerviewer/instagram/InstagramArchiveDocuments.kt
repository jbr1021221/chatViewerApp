package com.messengerviewer.instagram

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.messengerviewer.ArchiveEntry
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
    internal data class Thread(
        val folder: Uri,
        val fallbackTitle: String,
        val parts: List<ArchiveEntry>,
        val section: InstagramSection = InstagramSection.INBOX
    )
    internal data class Selection(val threads: List<Thread>, val canInferOwner: Boolean)

    private companion object {
        // A process-local cache of exact summaries in the current parser's format.
        val summaries = SummaryCache<InstagramPartPreview>()
    }

    fun discover(tree: Uri, checkActive: () -> Unit = {}): Selection {
        val name = runCatching {
            val id = if (DocumentsContract.isDocumentUri(context, tree)) DocumentsContract.getDocumentId(tree)
                else DocumentsContract.getTreeDocumentId(tree)
            val document = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            DocumentFile.fromSingleUri(context, document)?.name ?: id.substringAfterLast('/').substringAfterLast(':')
        }.getOrDefault("Instagram")
        val root = ArchiveEntry(name, tree, true)
        val result = discoverInstagram(root.location()) { folder ->
            checkActive()
            context.archiveChildren(folder.uri, includeMetadata = true).map(ArchiveEntry::location)
        }
        return Selection(result.threads.map {
            Thread(it.folder.value.uri, it.folder.name, it.parts.map(InstagramEntry<ArchiveEntry>::value), it.section)
        }, result.canInferOwner)
    }

    fun openThread(folder: Uri, fallbackTitle: String): Thread =
        Thread(folder, fallbackTitle, context.archiveChildren(folder, includeMetadata = true)
            .filter { !it.isDirectory && instagramPartNumber(it.name) != null })

    fun prefix(thread: Thread, checkActive: () -> Unit = {}): InstagramPrefix? {
        val previews = thread.parts.sortedBy { instagramPartNumber(it.name) }.mapNotNull { file ->
            checkActive()
            val cached = summaries.cached(file)
            if (cached == null) readInstagramPrefix(source(file), checkActive)
            else InstagramPrefix(cached.title, cached.declaredParticipants, cached.latest)
        }
        if (previews.isEmpty()) return null
        return InstagramPrefix(
            previews.firstNotNullOfOrNull { it.title },
            previews.flatMap { it.participants }.distinct(),
            previews.mapNotNull { it.latest }.maxByOrNull { it.timestamp }
        )
    }

    fun cachedSummary(thread: Thread): InstagramSummary? {
        val entries = thread.parts.associate { file ->
            val summary = summaries.cached(file) ?: return null
            checkNotNull(instagramPartNumber(file.name)) to summary
        }
        return readInstagramSummary(sources(thread), thread.fallbackTitle) { entries[it.number] }.archive
    }

    fun summary(
        thread: Thread,
        checkActive: () -> Unit = {}
    ): InstagramArchiveResult<InstagramSummary> {
        val files = thread.parts.associateBy { instagramPartNumber(it.name) }
        return readInstagramSummary(sources(thread), thread.fallbackTitle) { part ->
            checkActive()
            summaries.read(checkNotNull(files[part.number])) { readInstagramPartPreview(part, checkActive) }
        }
    }

    fun read(thread: Thread, checkActive: () -> Unit = {}): InstagramArchiveResult<InstagramConversation> =
        readInstagramConversation(sources(thread), checkActive)

    /** Index one granted conversation or attachment folder. Call on demand for media. */
    fun mediaIndex(folder: Uri, checkActive: () -> Unit = {}): InstagramMediaIndex<Uri> {
        val pending = ArrayDeque<Pair<Uri, String>>()
        pending.add(folder to "")
        val visited = mutableSetOf<Uri>()
        val files = mutableListOf<Pair<String, Uri>>()
        while (pending.isNotEmpty()) {
            checkActive()
            val (directory, prefix) = pending.removeFirst()
            if (!visited.add(directory)) continue
            for (entry in context.archiveChildren(directory)) {
                val path = prefix + entry.name
                if (entry.isDirectory) pending.add(entry.uri to "$path/")
                else files.add(path to entry.uri)
            }
        }
        return InstagramMediaIndex(files)
    }

    private fun sources(thread: Thread) = thread.parts.map(::source)

    private fun source(entry: ArchiveEntry) = InstagramArchivePart(checkNotNull(instagramPartNumber(entry.name))) {
        context.contentResolver.openInputStream(entry.uri)?.bufferedReader(Charsets.UTF_8)
    }
}

private fun ArchiveEntry.location() = InstagramEntry(this, name, isDirectory)
