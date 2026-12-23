package com.messengerviewer.imports

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.messengerviewer.archiveChildren
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.coroutineContext

/** Copies a chosen folder (or one export file) into the app. A partial copy is never kept. */
internal class ArchiveImporter(private val context: Context) {
    data class Progress(val files: Int, val totalFiles: Int, val bytes: Long, val totalBytes: Long, val scanning: Boolean)

    class NotEnoughSpace(val needed: Long, val free: Long) : IOException("Not enough space")
    class CopyFailed : IOException("A file did not copy completely")

    private data class Item(val uri: Uri, val path: String, val size: Long, val modified: Long)

    suspend fun import(source: Uri, sourceLabel: String, onProgress: (Progress) -> Unit): ImportedArchives.Info =
        withContext(Dispatchers.IO) {
            ImportedArchives.clearStaging(context)
            val isTree = DocumentsContract.isTreeUri(source)
            val name = ImportPaths.uniqueName(displayName(source, isTree), emptySet())
            val items = mutableListOf<Item>()
            val dirs = mutableListOf<String>()
            if (isTree) scan(source, name, items, dirs, onProgress) else {
                val (size, modified) = sizeAndDate(source)
                items += Item(source, name, size, modified)
            }
            val total = items.sumOf { it.size }
            val root = ImportedArchives.root(context)
            val free = root.usableSpace
            val reserve = 64L * 1024 * 1024
            if (total + reserve > free) throw NotEnoughSpace(total + reserve, free)

            val id = UUID.randomUUID().toString().substring(0, 8)
            val staging = ImportedArchives.stagingDir(context, id)
            try {
                dirs.forEach { File(staging, it).mkdirs() }
                var copied = 0L
                var lastReport = 0L
                items.forEachIndexed { index, item ->
                    coroutineContext.ensureActive()
                    val target = File(staging, item.path).apply { parentFile?.mkdirs() }
                    var written = 0L
                    val input = context.contentResolver.openInputStream(item.uri) ?: throw CopyFailed()
                    input.use { inp ->
                        target.outputStream().use { out ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                val read = inp.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                written += read
                                copied += read
                                val now = System.currentTimeMillis()
                                if (now - lastReport > 150) {
                                    coroutineContext.ensureActive()
                                    lastReport = now
                                    onProgress(Progress(index, items.size, copied, total, scanning = false))
                                }
                            }
                        }
                    }
                    if (item.size > 0 && written != item.size) throw CopyFailed()
                    if (item.modified > 0) target.setLastModified(item.modified)
                }
                onProgress(Progress(items.size, items.size, copied, total, scanning = false))
                val info = ImportedArchives.Info(id, name, sourceLabel, copied, items.size,
                    System.currentTimeMillis(), isFile = !isTree)
                if (!ImportedArchives.commit(context, staging, info)) throw CopyFailed()
                info
            } catch (e: Throwable) {
                staging.deleteRecursively()
                throw e
            }
        }

    private suspend fun scan(folder: Uri, path: String, items: MutableList<Item>, dirs: MutableList<String>,
                             onProgress: (Progress) -> Unit) {
        coroutineContext.ensureActive()
        dirs += path
        val taken = mutableSetOf<String>()
        for (entry in context.archiveChildren(folder, includeMetadata = true)) {
            val child = "$path/${ImportPaths.uniqueName(entry.name, taken).also { taken += it }}"
            if (entry.isDirectory) scan(entry.uri, child, items, dirs, onProgress)
            else items += Item(entry.uri, child, entry.size, entry.modified)
        }
        onProgress(Progress(items.size, 0, items.sumOf { it.size }, 0, scanning = true))
    }

    private fun displayName(uri: Uri, isTree: Boolean): String = runCatching {
        val doc = if (isTree) DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) else uri
        context.contentResolver.query(doc, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: "Archive"

    private fun sizeAndDate(uri: Uri): Pair<Long, Long> = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null, null, null)?.use {
            if (!it.moveToFirst()) null else Pair(
                if (it.isNull(0)) 0L else it.getLong(0),
                if (it.columnCount < 2 || it.isNull(1)) 0L else it.getLong(1)
            )
        }
    }.getOrNull() ?: Pair(0L, 0L)
}
