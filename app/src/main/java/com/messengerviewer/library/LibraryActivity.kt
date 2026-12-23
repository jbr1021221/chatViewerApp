package com.messengerviewer.library

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.messengerviewer.R
import com.messengerviewer.imports.ImportChoice
import com.messengerviewer.imports.ImportedArchives
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Every imported download, grouped by platform, with the account's own name ("you"). */
class LibraryActivity : AppCompatActivity() {
    private lateinit var content: LinearLayout
    private var loading: Job? = null

    private val zipPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { zips ->
        when {
            zips.isEmpty() -> Unit
            zips.size == 1 -> ImportChoice.importZipsToLibrary(this, zips, together = false, ::refresh)
            else -> MaterialAlertDialogBuilder(this)
                .setTitle(R.string.library_parts_title)
                .setMessage(R.string.library_parts_message)
                .setPositiveButton(R.string.library_parts_separate) { _, _ ->
                    ImportChoice.importZipsToLibrary(this, zips, together = false, ::refresh)
                }
                .setNeutralButton(R.string.library_parts_together) { _, _ ->
                    ImportChoice.importZipsToLibrary(this, zips, together = true, ::refresh)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
        if (folder != null) ImportChoice.importFolderToLibrary(this, folder, ::refresh)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_library)
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setTitle(R.string.library_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        content = findViewById(R.id.libraryContent)
        findViewById<View>(R.id.libraryImportZip).setOnClickListener {
            launch { zipPicker.launch(ImportChoice.ZIP_TYPES) }
        }
        findViewById<View>(R.id.libraryImportFolder).setOnClickListener { launch { folderPicker.launch(null) } }
        refresh()
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }

    private fun launch(open: () -> Unit) = try {
        open()
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
    }

    private fun refresh() {
        loading?.cancel()
        clear()
        content.addView(note(getString(R.string.library_reading)))
        loading = lifecycleScope.launch {
            val entries = withContext(Dispatchers.IO) {
                ImportedArchives.list(this@LibraryActivity).map { info ->
                    ensureActive()
                    LibraryIndex.load(this@LibraryActivity, info) { ensureActive() }
                }
            }
            render(entries)
        }
    }

    private fun clear() {
        while (content.childCount > 1) content.removeViewAt(1)
    }

    private fun render(entries: List<LibraryEntry>) {
        clear()
        if (entries.isEmpty()) {
            content.addView(note(getString(R.string.library_empty)))
            return
        }
        val groups = listOf(
            R.string.library_section_messenger to entries.filter {
                it.kind == LibraryKind.MESSENGER_JSON || it.kind == LibraryKind.FACEBOOK_JSON
            },
            R.string.library_section_instagram to entries.filter { it.kind == LibraryKind.INSTAGRAM_JSON },
            R.string.library_section_whatsapp to entries.filter { it.kind == LibraryKind.WHATSAPP },
            R.string.library_section_unreadable to entries.filter { it.kind.platform == null }
        )
        for ((title, group) in groups) {
            if (group.isEmpty()) continue
            content.addView(TextView(this).apply {
                setText(title)
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
                setTextColor(getColor(R.color.chat_msg_on_surface))
                setPadding(0, dp(8), 0, dp(8))
            })
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.archive_panel)
                showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
                dividerDrawable = obtainStyledAttributes(intArrayOf(android.R.attr.listDivider)).run {
                    getDrawable(0).also { recycle() }
                }
            }
            group.forEach { entry -> panel.addView(row(entry)) }
            content.addView(panel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(16) })
        }
    }

    private fun row(entry: LibraryEntry) = TextView(this, null, 0, R.style.SettingsFolderRow).apply {
        val size = Formatter.formatShortFileSize(this@LibraryActivity, entry.info.bytes)
        text = when (entry.kind) {
            LibraryKind.META_HTML -> "${entry.info.name}\n${getString(R.string.library_html)}"
            LibraryKind.UNKNOWN -> "${entry.info.name}\n${getString(R.string.library_unknown)}"
            else -> getString(R.string.library_row, entry.info.name,
                entry.owner?.let { getString(R.string.library_owner, it) } ?: getString(R.string.library_owner_unknown),
                entry.chats.size, size)
        }
        setTextColor(getColor(R.color.chat_msg_on_surface))
        isClickable = true
        setOnClickListener { actions(entry) }
    }

    private fun actions(entry: LibraryEntry) {
        val canSetOwner = entry.kind.platform != null && entry.chats.isNotEmpty()
        val items = listOfNotNull(
            getString(R.string.library_choose_owner).takeIf { canSetOwner },
            getString(R.string.library_delete)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(entry.info.name)
            .setItems(items.toTypedArray()) { _, which ->
                if (canSetOwner && which == 0) chooseOwner(entry) else confirmDelete(entry)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseOwner(entry: LibraryEntry) {
        val people = LibraryIndex.people(entry)
        val names = listOf(getString(R.string.library_owner_clear)) + people
        val current = entry.owner?.let { people.indexOf(it) + 1 } ?: 0
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.library_set_owner)
            .setSingleChoiceItems(names.toTypedArray(), current) { dialog, index ->
                LibraryIndex.chooseOwner(this, entry.info.id, people.getOrNull(index - 1))
                dialog.dismiss()
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(entry: LibraryEntry) {
        val inUse = ImportedArchives.inUse(this, entry.info)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.import_delete_title)
            .setMessage(if (inUse) getString(R.string.import_delete_in_use)
                else getString(R.string.import_delete_unused, Formatter.formatShortFileSize(this, entry.info.bytes)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.import_delete) { _, _ ->
                ImportedArchives.delete(this, entry.info)
                ImportedArchives.forgetReferences(this, entry.info)
                LibraryIndex.chooseOwner(this, entry.info.id, null)
                refresh()
            }
            .show()
    }

    private fun note(text: String) = TextView(this).apply {
        this.text = text
        setTextAppearance(R.style.ArchiveNote)
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}
