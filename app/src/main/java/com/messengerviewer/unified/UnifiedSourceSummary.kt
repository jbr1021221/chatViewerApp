package com.messengerviewer.unified

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import com.messengerviewer.ArchiveEntry
import com.messengerviewer.R
import com.messengerviewer.SummaryCache
import com.messengerviewer.instagram.InstagramArchiveDocuments
import com.messengerviewer.whatsapp.WhatsAppParser
import java.io.File
import java.util.TimeZone

internal val ChatPlatform.sourceName get() = when (this) {
    ChatPlatform.WHATSAPP -> "WhatsApp"
    ChatPlatform.MESSENGER -> "Messenger"
    ChatPlatform.INSTAGRAM -> "Instagram"
}

internal val ChatPlatform.sourceIcon: Int get() = when (this) {
    ChatPlatform.WHATSAPP -> R.drawable.ic_whatsapp
    ChatPlatform.MESSENGER -> R.drawable.ic_messenger
    ChatPlatform.INSTAGRAM -> R.drawable.ic_instagram
}

internal data class UnifiedSourceSummary(
    val count: Int,
    val first: Long?,
    val last: Long?,
    val participants: List<String>,
    val unreadableParts: Int = 0
)

private val summaries = SummaryCache<UnifiedSourceSummary>()

internal fun Context.sourceFileName(uri: Uri): String {
    return runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Export"
}

internal fun Context.sourceDisplayName(source: UnifiedSource): String {
    val uri = Uri.parse(source.exportUri)
    if (source.platform != ChatPlatform.INSTAGRAM) return sourceFileName(uri)
    return runCatching {
        val id = if (DocumentsContract.isDocumentUri(this, uri)) DocumentsContract.getDocumentId(uri)
            else DocumentsContract.getTreeDocumentId(uri)
        sourceFileName(DocumentsContract.buildDocumentUriUsingTree(uri, id))
    }.getOrDefault(source.platform.sourceName)
}

internal fun Context.inspectSource(source: UnifiedSource): UnifiedSourceSummary? {
    val uri = Uri.parse(source.exportUri)
    if (source.platform == ChatPlatform.INSTAGRAM) {
        val documents = InstagramArchiveDocuments(this)
        val result = documents.summary(documents.openThread(uri, source.label))
        val archive = result.archive ?: return null
        return UnifiedSourceSummary(
            archive.preview.count, archive.firstTimestamp, archive.preview.timestamp.takeIf { it > 0 },
            archive.participants, result.unreadableParts.size
        )
    }
    val file = if (uri.scheme == "file") uri.path?.let(::File) else null
    val metadata = if (file != null) file.length() to file.lastModified() else runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)
            ?.use { cursor ->
                fun value(column: String) = cursor.getColumnIndex(column).let { if (it < 0) 0L else cursor.getLong(it) }
                if (cursor.moveToFirst()) value(OpenableColumns.SIZE) to value(Document.COLUMN_LAST_MODIFIED) else null
            }
    }.getOrNull() ?: (0L to 0L)
    val key = ArchiveEntry("${source.platform.name}:${TimeZone.getDefault().id}", uri, false, metadata.first, metadata.second)
    return summaries.read(key) {
        contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
            var count = 0
            var first: Long? = null
            var last: Long? = null
            val names = linkedSetOf<String>()
            fun record(time: Long, name: String) {
                count++
                if (time > 0) {
                    if (first == null || time < first!!) first = time
                    if (last == null || time > last!!) last = time
                }
                if (name.isNotBlank()) names.add(name)
            }
            when (source.platform) {
                ChatPlatform.WHATSAPP -> WhatsAppParser.parse(reader).messages.forEach {
                    if (!it.isSystem) record(it.timestamp, it.senderName)
                }
                ChatPlatform.MESSENGER -> readUnifiedMessenger(reader, { names.addAll(it.filter(String::isNotBlank)) }) {
                    record(it.effectiveTimestamp, it.effectiveSenderName)
                }
                ChatPlatform.INSTAGRAM -> return@use null
            }
            UnifiedSourceSummary(count, first, last, names.toList())
        }
    }
}
