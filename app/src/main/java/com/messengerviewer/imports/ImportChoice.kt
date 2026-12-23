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
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * After a folder or export file is picked: import a private copy into the app, or link the original
 * in place as before. Either way [onReady] receives the link the screen should save and read.
 */
internal object ImportChoice {
    fun ask(activity: AppCompatActivity, picked: Uri, sourceLabel: String, onReady: (Uri) -> Unit) {
        val isFolder = DocumentsContract.isTreeUri(picked)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.import_choice_title)
            .setMessage(if (isFolder) R.string.import_choice_folder else R.string.import_choice_file)
            .setPositiveButton(R.string.import_choice_import) { _, _ -> import(activity, picked, sourceLabel, onReady) }
            .setNeutralButton(R.string.import_choice_link) { _, _ ->
                if (keepAccess(activity, picked)) onReady(picked)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun keepAccess(activity: AppCompatActivity, uri: Uri): Boolean = try {
        activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (_: SecurityException) {
        Toast.makeText(activity, R.string.person_keep_access_error, Toast.LENGTH_LONG).show()
        false
    }

    private fun import(activity: AppCompatActivity, picked: Uri, sourceLabel: String, onReady: (Uri) -> Unit) {
        // Hold access for the whole copy, then hand it back: the app reads only its own copy afterwards.
        val held = runCatching {
            activity.contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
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
                val info = ArchiveImporter(activity).import(picked, sourceLabel) { p ->
                    activity.runOnUiThread {
                        if (p.scanning) {
                            status.text = activity.getString(R.string.import_progress_scan_count, p.files, size(p.bytes))
                        } else {
                            bar.isIndeterminate = false
                            bar.progress = if (p.totalBytes > 0) (p.bytes * 100 / p.totalBytes).toInt() else 100
                            status.text = activity.getString(R.string.import_progress_copy,
                                p.files, p.totalFiles, size(p.bytes), size(p.totalBytes))
                        }
                    }
                }
                dialog.dismiss()
                Toast.makeText(activity, activity.getString(R.string.import_done, size(info.bytes)), Toast.LENGTH_LONG).show()
                onReady(ImportedArchives.uriFor(activity, info))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArchiveImporter.NotEnoughSpace) {
                dialog.dismiss()
                failed(activity, activity.getString(R.string.import_failed_space, size(e.needed), size(e.free)))
            } catch (e: Exception) {
                dialog.dismiss()
                failed(activity, activity.getString(R.string.import_failed_copy))
            } finally {
                if (held) runCatching {
                    activity.contentResolver.releasePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION)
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

    private fun failed(activity: AppCompatActivity, message: String) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.import_failed_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
