package com.messengerviewer.imports

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.messengerviewer.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * After a folder or export file is picked: import a private copy into the app, or link the original
 * in place as before. Either way [onReady] receives the link the screen should save and read.
 * ZIP files are always imported; the app then finds the right folder or export inside them.
 */
internal object ImportChoice {
    /** MIME types offered when picking ZIP parts. Some providers label ZIPs as generic binaries. */
    val ZIP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/x-zip", "application/octet-stream")

    /** What a ZIP should be opened as once unpacked. */
    enum class ZipTarget(val label: Int) {
        MESSENGER(R.string.import_source_messenger),
        WHATSAPP(R.string.import_source_whatsapp),
        INSTAGRAM(R.string.import_source_instagram)
    }

    /** First step when adding a source: a folder (import or link) or ZIP file(s) (import). */
    fun chooseSource(activity: AppCompatActivity, folderLabel: Int, folder: () -> Unit, zip: () -> Unit) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.import_source_title)
            .setItems(arrayOf(activity.getString(folderLabel), activity.getString(R.string.import_source_zip))) { _, which ->
                if (which == 0) folder() else zip()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun ask(activity: AppCompatActivity, picked: Uri, sourceLabel: String, onReady: (Uri) -> Unit) {
        val isFolder = DocumentsContract.isTreeUri(picked)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.import_choice_title)
            .setMessage(if (isFolder) R.string.import_choice_folder else R.string.import_choice_file)
            .setPositiveButton(R.string.import_choice_import) { _, _ ->
                run(activity, listOf(picked), { p -> ArchiveImporter(activity).import(picked, sourceLabel, p) }) { info ->
                    complete(activity, info)
                    onReady(ImportedArchives.uriFor(activity, info))
                }
            }
            .setNeutralButton(R.string.import_choice_link) { _, _ ->
                if (keepAccess(activity, picked)) onReady(picked)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Imports ZIP parts as one archive, then hands over the folder that the [target]'s list reads. */
    fun importZip(activity: AppCompatActivity, zips: List<Uri>, target: ZipTarget, onReady: (Uri) -> Unit) {
        if (zips.isEmpty()) return
        val label = activity.getString(target.label)
        run(activity, zips, { p -> ArchiveImporter(activity).importZips(zips, label, p) }) { info ->
            val files = withContext(Dispatchers.IO) { ImportedArchives.files(activity, info) }
            val folder = when (target) {
                ZipTarget.INSTAGRAM -> ""
                ZipTarget.MESSENGER -> ZipPaths.bestFolder(files) { it.endsWith(".json", ignoreCase = true) }
                ZipTarget.WHATSAPP -> ZipPaths.bestFolder(files) { it.endsWith(".txt", ignoreCase = true) }
            }
            if (folder == null) {
                if (!info.reused) withContext(Dispatchers.IO) { ImportedArchives.delete(activity, info) }
                failed(activity, activity.getString(R.string.import_zip_nothing_found, label))
            } else {
                complete(activity, info)
                onReady(ImportedArchives.folderUri(activity, info, folder))
            }
        }
    }

    /**
     * For a Unified person: imports ZIP parts, then picks the export file inside (asking when there
     * are several) and hands over the file and its folder, so its media is found too.
     */
    fun importZipExport(activity: AppCompatActivity, zips: List<Uri>, extension: String,
                        onReady: (export: Uri, folder: Uri) -> Unit) {
        if (zips.isEmpty()) return
        val label = activity.getString(R.string.import_source_unified)
        run(activity, zips, { p -> ArchiveImporter(activity).importZips(zips, label, p) }) { info ->
            val files = withContext(Dispatchers.IO) { ImportedArchives.files(activity, info) }
            val exports = ZipPaths.matchingFiles(files) { it.endsWith(extension, ignoreCase = true) }
            fun use(path: String) {
                complete(activity, info)
                onReady(ImportedArchives.documentUri(activity, info, path),
                    ImportedArchives.folderUri(activity, info, path.substringBeforeLast('/', "")))
            }
            when (exports.size) {
                0 -> {
                    if (!info.reused) withContext(Dispatchers.IO) { ImportedArchives.delete(activity, info) }
                    failed(activity, activity.getString(R.string.import_zip_no_export, extension))
                }
                1 -> use(exports.single())
                else -> MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.import_zip_choose_export)
                    .setItems(exports.toTypedArray()) { _, index -> use(exports[index]) }
                    .setCancelable(false)
                    .show()
            }
        }
    }

    /**
     * Library imports: each ZIP becomes its own import, or all of them one import when they are parts
     * of one download. Imports run one after another; [done] runs after the last one.
     */
    fun importZipsToLibrary(activity: AppCompatActivity, zips: List<Uri>, together: Boolean, done: () -> Unit) {
        val label = activity.getString(R.string.library_title)
        val groups = if (together) listOf(zips) else zips.map { listOf(it) }
        fun next(index: Int) {
            if (index >= groups.size) { done(); return }
            val group = groups[index]
            run(activity, group, { p -> ArchiveImporter(activity).importZips(group, label, p) }) { info ->
                complete(activity, info)
                // Start the next import after this one has fully finished and restored the screen.
                activity.window.decorView.post { next(index + 1) }
            }
        }
        next(0)
    }

    /** Library import of a folder (always copied: the library reads only its own copies). */
    fun importFolderToLibrary(activity: AppCompatActivity, folder: Uri, done: () -> Unit) {
        val label = activity.getString(R.string.library_title)
        run(activity, listOf(folder), { p -> ArchiveImporter(activity).import(folder, label, p) }) { info ->
            complete(activity, info)
            done()
        }
    }

    private fun keepAccess(activity: AppCompatActivity, uri: Uri): Boolean = try {
        activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (_: SecurityException) {
        Toast.makeText(activity, R.string.person_keep_access_error, Toast.LENGTH_LONG).show()
        false
    }

    /** Runs one import with a progress dialog; the screen stays on and rotation waits until it ends. */
    private fun run(
        activity: AppCompatActivity,
        sources: List<Uri>,
        work: suspend ((ArchiveImporter.Progress) -> Unit) -> ImportedArchives.Info,
        done: suspend (ImportedArchives.Info) -> Unit
    ) {
        // Hold access for the whole copy, then hand it back: the app reads only its own copy afterwards.
        val held = sources.filter {
            runCatching {
                activity.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.isSuccess
        }
        val pad = (20 * activity.resources.displayMetrics.density).roundToInt()
        val status = TextView(activity).apply { setText(R.string.import_progress_scanning) }
        val bar = LinearProgressIndicator(activity).apply { isIndeterminate = true }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(status)
            addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad / 2 })
        }
        val window = activity.window
        val orientation = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        fun size(bytes: Long) = Formatter.formatShortFileSize(activity, bytes)

        lateinit var dialog: androidx.appcompat.app.AlertDialog
        val job = activity.lifecycleScope.launch {
            try {
                val info = work { p ->
                    activity.runOnUiThread {
                        when {
                            p.scanning -> status.text =
                                activity.getString(R.string.import_progress_scan_count, p.files, size(p.bytes))
                            p.unpacking -> {
                                bar.isIndeterminate = p.totalBytes <= 0
                                if (p.totalBytes > 0) bar.progress = (p.bytes * 100 / p.totalBytes).toInt()
                                val line = activity.getString(R.string.import_progress_unzip, p.files,
                                    size(p.bytes), size(p.totalBytes))
                                status.text = if (p.parts > 1)
                                    activity.getString(R.string.import_progress_part, p.part, p.parts) + "\n" + line
                                    else line
                            }
                            else -> {
                                bar.isIndeterminate = false
                                bar.progress = if (p.totalBytes > 0) (p.bytes * 100 / p.totalBytes).toInt() else 100
                                status.text = activity.getString(R.string.import_progress_copy,
                                    p.files, p.totalFiles, size(p.bytes), size(p.totalBytes))
                            }
                        }
                    }
                }
                dialog.dismiss()
                done(info)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArchiveImporter.NotEnoughSpace) {
                dialog.dismiss()
                failed(activity, activity.getString(R.string.import_failed_space, size(e.needed), size(e.free)))
            } catch (e: ArchiveImporter.BadZip) {
                dialog.dismiss()
                failed(activity, activity.getString(R.string.import_failed_zip))
            } catch (e: Exception) {
                dialog.dismiss()
                failed(activity, activity.getString(R.string.import_failed_copy))
            } finally {
                held.forEach {
                    runCatching {
                        activity.contentResolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.requestedOrientation = orientation
            }
        }
        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.import_progress_title)
            .setView(content)
            .setCancelable(false)
            .setNegativeButton(android.R.string.cancel) { _, _ -> job.cancel() }
            .show()
    }

    private fun complete(activity: AppCompatActivity, info: ImportedArchives.Info) {
        val size = Formatter.formatShortFileSize(activity, info.bytes)
        val message = if (info.reused) activity.getString(R.string.import_reused, info.name)
            else activity.getString(R.string.import_done, size)
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    /**
     * For a Unified Instagram source: imports the ZIP (or reuses it), then asks which conversation
     * (a folder holding message_1.json) belongs to this person, and hands over that folder.
     */
    fun importZipInstagramThread(activity: AppCompatActivity, zips: List<Uri>, onReady: (Uri) -> Unit) {
        if (zips.isEmpty()) return
        val label = activity.getString(R.string.import_source_unified)
        run(activity, zips, { p -> ArchiveImporter(activity).importZips(zips, label, p) }) { info ->
            val files = withContext(Dispatchers.IO) { ImportedArchives.files(activity, info) }
            val threads = ZipPaths.matchingFiles(files) { it == "message_1.json" }
                .map { it.substringBeforeLast('/', "") }
            fun use(folder: String) {
                complete(activity, info)
                onReady(ImportedArchives.folderUri(activity, info, folder))
            }
            when (threads.size) {
                0 -> {
                    if (!info.reused) withContext(Dispatchers.IO) { ImportedArchives.delete(activity, info) }
                    failed(activity, activity.getString(R.string.import_zip_nothing_found, activity.getString(R.string.import_source_instagram)))
                }
                1 -> use(threads.single())
                else -> MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.import_zip_choose_export)
                    .setItems(threads.map(ZipPaths::threadLabel).toTypedArray()) { _, index -> use(threads[index]) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun failed(activity: AppCompatActivity, message: String) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.import_failed_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
