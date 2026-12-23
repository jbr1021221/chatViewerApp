package com.messengerviewer

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log

internal data class ArchiveEntry(
    val name: String,
    val uri: Uri,
    val isDirectory: Boolean,
    val size: Long = 0,
    val modified: Long = 0
)

// Retain only summaries in memory. Providers without reliable metadata always reparse.
internal class SummaryCache<T : Any> {
    private val entries = android.util.LruCache<ArchiveEntry, T>(512)

    fun cached(file: ArchiveEntry): T? =
        if (file.modified > 0 && file.size > 0) entries.get(file) else null

    fun read(file: ArchiveEntry, load: () -> T?): T? {
        if (file.modified <= 0 || file.size <= 0) return load()
        return cached(file) ?: load()?.also { entries.put(file, it) }
    }
}

// Fetch names and types in one provider call instead of querying each DocumentFile.
internal fun Context.archiveChildren(folder: Uri, includeMetadata: Boolean = false): List<ArchiveEntry> {
    if (!DocumentsContract.isTreeUri(folder)) return emptyList()
    val id = if (DocumentsContract.isDocumentUri(this, folder)) {
        DocumentsContract.getDocumentId(folder)
    } else DocumentsContract.getTreeDocumentId(folder)
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, id)
    val base = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
    val columns = if (includeMetadata) base + arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED) else base
    return try {
        contentResolver.query(children, columns, null, null, null)?.use { cursor ->
            val size = cursor.getColumnIndex(Document.COLUMN_SIZE)
            val modified = cursor.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
            fun number(index: Int) = if (index < 0 || cursor.isNull(index)) 0L else cursor.getLong(index)
            buildList {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1) ?: continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(folder, cursor.getString(0))
                    add(ArchiveEntry(name, uri, cursor.getString(2) == Document.MIME_TYPE_DIR,
                        number(size), number(modified)))
                }
            }
        }.orEmpty()
    } catch (e: Exception) {
        if (includeMetadata) return archiveChildren(folder)
        Log.w("ArchiveFolder", "Could not list archive folder", e)
        emptyList()
    }
}
