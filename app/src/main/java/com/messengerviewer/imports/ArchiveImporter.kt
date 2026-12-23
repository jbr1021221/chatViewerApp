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
    data class Progress(val files: Int, val totalFiles: Int, val bytes: Long, val totalBytes: Long, val scanning: Boolean,
                        val unpacking: Boolean = false, val part: Int = 1, val parts: Int = 1)

    class NotEnoughSpace(val needed: Long, val free: Long) : IOException("Not enough space")
    class CopyFailed : IOException("A file did not copy completely")
    class BadZip : IOException("The ZIP file is damaged, incomplete or not a ZIP")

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

    /**
     * Unpacks one or more ZIP parts into a single import. Entries are read through each ZIP's
     * central directory (not streamed), so every listed file is unpacked and its size checked;
     * unsafe paths and macOS junk are skipped. Anything missing or short fails the whole import.
     */
    suspend fun importZips(zips: List<Uri>, sourceLabel: String, onProgress: (Progress) -> Unit): ImportedArchives.Info =
        withContext(Dispatchers.IO) {
            ImportedArchives.clearStaging(context)
            val name = ImportPaths.uniqueName(ZipPaths.importName(displayName(zips.first(), false)), emptySet())
            // Reuse only when every part's size is known, so two different ZIPs never match by name alone.
            val parts = zips.map { displayName(it, false) to sizeAndDate(it).first }
            val origin = if (parts.all { it.second > 0 }) parts.joinToString("|") { "${it.first}:${it.second}" } else ""
            if (origin.isNotEmpty()) ImportedArchives.list(context).firstOrNull { it.origin == origin && !it.isFile }
                ?.let { return@withContext it.copy(reused = true) }
            val root = ImportedArchives.root(context)
            val reserve = 64L * 1024 * 1024
            val id = UUID.randomUUID().toString().substring(0, 8)
            val staging = ImportedArchives.stagingDir(context, id)
            val copies = ImportedArchives.stagingDir(context, "$id-zips")
            val open = mutableListOf<java.io.Closeable>()
            try {
                onProgress(Progress(0, 0, 0, 0, scanning = true))
                val parts = zips.map { openZip(it, copies, root, reserve, open) }
                val total = parts.sumOf { zip -> zip.entries().asSequence().sumOf { it.size.coerceAtLeast(0) } }
                if (total + reserve > root.usableSpace) throw NotEnoughSpace(total + reserve, root.usableSpace)

                val base = File(staging, name).apply { mkdirs() }
                val paths = mutableSetOf<String>()
                var written = 0L
                var lastReport = 0L
                val buffer = ByteArray(256 * 1024)
                parts.forEachIndexed { part, zip ->
                    for (entry in zip.entries().asSequence().toList()) {
                        coroutineContext.ensureActive()
                        val path = ZipPaths.safeEntryPath(entry.name) ?: continue
                        val target = File(base, path)
                        if (entry.isDirectory) { target.mkdirs(); continue }
                        if (root.usableSpace < reserve) throw NotEnoughSpace(total + reserve, root.usableSpace)
                        target.parentFile?.mkdirs()
                        var copied = 0L
                        zip.getInputStream(entry).use { input ->
                            target.outputStream().use { out ->
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    out.write(buffer, 0, read)
                                    copied += read
                                    written += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastReport > 150) {
                                        coroutineContext.ensureActive()
                                        lastReport = now
                                        onProgress(Progress(paths.size, 0, written, total, scanning = false,
                                            unpacking = true, part = part + 1, parts = parts.size))
                                    }
                                }
                            }
                        }
                        if (entry.size >= 0 && copied != entry.size) throw CopyFailed()
                        if (entry.time > 0) target.setLastModified(entry.time)
                        paths += path
                    }
                }
                if (paths.isEmpty()) throw BadZip()
                onProgress(Progress(paths.size, paths.size, written, total, scanning = false,
                    unpacking = true, part = parts.size, parts = parts.size))
                open.forEach { runCatching { it.close() } }
                open.clear()
                copies.deleteRecursively()
                val info = ImportedArchives.Info(id, name, sourceLabel, written, paths.size,
                    System.currentTimeMillis(), isFile = false, origin = origin)
                if (!ImportedArchives.commit(context, staging, info)) throw CopyFailed()
                info
            } catch (e: java.util.zip.ZipException) {
                staging.deleteRecursively()
                throw BadZip()
            } catch (e: java.io.EOFException) {
                staging.deleteRecursively()
                throw BadZip()
            } catch (e: Throwable) {
                staging.deleteRecursively()
                throw e
            } finally {
                open.forEach { runCatching { it.close() } }
                copies.deleteRecursively()
            }
        }

    /**
     * Opens a ZIP for random access. A file-backed document is opened in place through its
     * descriptor; anything else (cloud or streamed providers) is first copied to a temporary file.
     */
    private suspend fun openZip(uri: Uri, copies: File, root: File, reserve: Long,
                                open: MutableList<java.io.Closeable>): java.util.zip.ZipFile {
        val fd = context.contentResolver.openFileDescriptor(uri, "r")
        if (fd != null) {
            open += fd
            runCatching { java.util.zip.ZipFile(File("/proc/self/fd/${fd.fd}")) }.getOrNull()?.let {
                open += it
                return it
            }
        }
        val size = sizeAndDate(uri).first
        if (size + reserve > root.usableSpace) throw NotEnoughSpace(size + reserve, root.usableSpace)
        copies.mkdirs()
        val temp = File.createTempFile("part", ".zip", copies)
        val input = context.contentResolver.openInputStream(uri) ?: throw BadZip()
        input.use { inp -> temp.outputStream().use { out -> inp.copyTo(out, 256 * 1024) } }
        coroutineContext.ensureActive()
        return java.util.zip.ZipFile(temp).also { open += it }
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
