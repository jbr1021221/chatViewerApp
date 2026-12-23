package com.messengerviewer.imports

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/**
 * Read-only view of the app's imported archives. It publishes no roots, so it never appears in the
 * system file picker or Files app; only this app (and anything it grants a single link to) reads it.
 */
class ImportedArchivesProvider : DocumentsProvider() {
    private val defaultDocument = arrayOf(
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS
    )

    override fun onCreate() = true

    private fun root() = ImportedArchives.root(requireNotNull(context))

    private fun file(docId: String): File =
        ImportPaths.resolve(root(), docId)?.takeIf { it.exists() } ?: throw FileNotFoundException("Missing document")

    override fun queryRoots(projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_FLAGS))

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: defaultDocument).apply { addRow(this, documentId, file(documentId)) }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val parent = file(parentDocumentId)
        return MatrixCursor(projection ?: defaultDocument).apply {
            parent.listFiles().orEmpty().sortedBy { it.name }.forEach { addRow(this, "$parentDocumentId/${it.name}", it) }
        }
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String) =
        ImportPaths.isChild(parentDocumentId, documentId)

    override fun getDocumentType(documentId: String): String = mimeType(file(documentId))

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode.contains('w') || mode.contains('t')) throw SecurityException("Imported archives are read-only")
        return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun addRow(cursor: MatrixCursor, docId: String, file: File) {
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, docId)
            add(Document.COLUMN_DISPLAY_NAME, file.name)
            add(Document.COLUMN_MIME_TYPE, mimeType(file))
            add(Document.COLUMN_SIZE, if (file.isFile) file.length() else null)
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, 0)
        }
    }

    private fun mimeType(file: File): String = when {
        file.isDirectory -> Document.MIME_TYPE_DIR
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: when (file.extension.lowercase()) {
                "json" -> "application/json"
                "txt" -> "text/plain"
                "opus" -> "audio/ogg"
                else -> "application/octet-stream"
            }
    }
}
