package com.messengerviewer

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import com.messengerviewer.imports.ImportChoice
import com.messengerviewer.imports.ImportedArchives
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.messengerviewer.unified.CreatePersonActivity
import com.messengerviewer.unified.EditPersonActivity
import com.messengerviewer.unified.PersonProfileStore

internal class FolderSettings(private val activity: SettingsActivity) {
    private val folders = ArchiveFolders(activity)
    private val messenger = activity.findViewById<TextView>(R.id.messengerFolder)
    private val instagram = activity.findViewById<TextView>(R.id.instagramFolder)
    private val whatsapp = activity.findViewById<TextView>(R.id.whatsappFolders)

    private fun treePicker(label: Int, save: (Uri) -> Unit) =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) ImportChoice.ask(activity, uri, activity.getString(label)) {
                save(it)
                updateLabels()
            }
        }

    private val messengerPicker = treePicker(R.string.import_source_messenger) { folders.messengerTree = it }
    private val instagramPicker = treePicker(R.string.import_source_instagram) { folders.instagramTree = it }
    private val whatsappPicker = treePicker(R.string.import_source_whatsapp) { folders.addWhatsApp(it.toString(), isTree = true) }
    private val imports = activity.findViewById<TextView>(R.id.importedArchives)

    private fun zipPicker(target: ImportChoice.ZipTarget, save: (Uri) -> Unit) =
        activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { zips ->
            ImportChoice.importZip(activity, zips, target) {
                save(it)
                updateLabels()
            }
        }

    private val messengerZip = zipPicker(ImportChoice.ZipTarget.MESSENGER) { folders.messengerTree = it }
    private val instagramZip = zipPicker(ImportChoice.ZipTarget.INSTAGRAM) { folders.instagramTree = it }
    private val whatsappZip = zipPicker(ImportChoice.ZipTarget.WHATSAPP) { folders.addWhatsApp(it.toString(), isTree = true) }

    private fun pick(folder: () -> Unit, zip: androidx.activity.result.ActivityResultLauncher<Array<String>>) =
        ImportChoice.chooseSource(activity, R.string.import_source_folder, folder) {
            try {
                zip.launch(ImportChoice.ZIP_TYPES)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(activity, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    private val pathPicker = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(InAppFolderPickerActivity.RESULT_FOLDER_PATH)?.let {
                folders.addWhatsApp(it, isTree = false)
                updateLabels()
            }
        }
    }

    init {
        updateLabels()
        messenger.setOnClickListener {
            pick({
                try {
                    messengerPicker.launch(folders.messengerTree)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(activity, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
                }
            }, messengerZip)
        }
        instagram.setOnClickListener {
            pick({
                try {
                    instagramPicker.launch(folders.instagramTree)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(activity, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
                }
            }, instagramZip)
        }
        whatsapp.setOnClickListener {
            pick({
                // Package visibility can hide a working picker from resolveActivity.
                try {
                    whatsappPicker.launch(null)
                } catch (_: ActivityNotFoundException) {
                    pathPicker.launch(Intent(activity, InAppFolderPickerActivity::class.java))
                }
            }, whatsappZip)
        }
        activity.findViewById<TextView>(R.id.unifiedFolders).setOnClickListener { choosePerson() }
        imports.setOnClickListener { manageImports() }
    }

    fun refresh() = updateLabels()

    private fun manageImports() {
        val all = ImportedArchives.list(activity)
        if (all.isEmpty()) return
        val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
        val rows = all.map { info ->
            activity.getString(R.string.import_list_item, info.name, info.source,
                Formatter.formatShortFileSize(activity, info.bytes), date.format(java.util.Date(info.created)),
                activity.getString(if (ImportedArchives.inUse(activity, info)) R.string.import_in_use else R.string.import_not_used))
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.import_list_title)
            .setItems(rows.toTypedArray()) { _, index -> confirmDelete(all[index]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(info: ImportedArchives.Info) {
        val inUse = ImportedArchives.inUse(activity, info)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.import_delete_title)
            .setMessage(if (inUse) activity.getString(R.string.import_delete_in_use)
                else activity.getString(R.string.import_delete_unused, Formatter.formatShortFileSize(activity, info.bytes)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.import_delete) { _, _ ->
                ImportedArchives.delete(activity, info)
                ImportedArchives.forgetReferences(activity, info)
                updateLabels()
            }
            .show()
    }

    private fun updateLabels() {
        val name = folders.messengerTree?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
        messenger.text = if (name.isNullOrBlank()) activity.getString(R.string.settings_messenger_choose)
            else activity.getString(R.string.settings_messenger_change, name)
        val instagramName = folders.instagramTree?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
        instagram.text = if (instagramName.isNullOrBlank()) activity.getString(R.string.settings_instagram_choose)
            else activity.getString(R.string.settings_instagram_change, instagramName)
        val imported = ImportedArchives.list(activity)
        imports.text = if (imported.isEmpty()) activity.getString(R.string.import_settings_none)
            else activity.getString(R.string.import_settings_summary, imported.size,
                Formatter.formatShortFileSize(activity, imported.sumOf { it.bytes }))
        val count = folders.whatsappEntries.size
        whatsapp.text = if (count == 0) activity.getString(R.string.settings_whatsapp_choose)
            else activity.resources.getQuantityString(R.plurals.settings_whatsapp_add, count, count)
    }

    private fun choosePerson() {
        val people = PersonProfileStore.getAll(activity)
        if (people.isEmpty()) {
            activity.startActivity(Intent(activity, CreatePersonActivity::class.java))
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.settings_choose_person)
            .setItems(people.map { it.displayName }.toTypedArray()) { _, index ->
                activity.startActivity(Intent(activity, EditPersonActivity::class.java)
                    .putExtra(EditPersonActivity.EXTRA_PROFILE_ID, people[index].id))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
