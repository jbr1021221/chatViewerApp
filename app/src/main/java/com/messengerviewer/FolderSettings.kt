package com.messengerviewer

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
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

    private fun treePicker(save: (Uri) -> Unit) =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                try {
                    activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    save(uri)
                    updateLabels()
                } catch (_: SecurityException) {
                    Toast.makeText(activity, R.string.person_keep_access_error, Toast.LENGTH_LONG).show()
                }
            }
        }

    private val messengerPicker = treePicker { folders.messengerTree = it }
    private val instagramPicker = treePicker { folders.instagramTree = it }
    private val whatsappPicker = treePicker { folders.addWhatsApp(it.toString(), isTree = true) }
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
            try {
                messengerPicker.launch(folders.messengerTree)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(activity, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
            }
        }
        instagram.setOnClickListener {
            try {
                instagramPicker.launch(folders.instagramTree)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(activity, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
            }
        }
        whatsapp.setOnClickListener {
            // Package visibility can hide a working picker from resolveActivity.
            try {
                whatsappPicker.launch(null)
            } catch (_: ActivityNotFoundException) {
                pathPicker.launch(Intent(activity, InAppFolderPickerActivity::class.java))
            }
        }
        activity.findViewById<TextView>(R.id.unifiedFolders).setOnClickListener { choosePerson() }
    }

    private fun updateLabels() {
        val name = folders.messengerTree?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
        messenger.text = if (name.isNullOrBlank()) activity.getString(R.string.settings_messenger_choose)
            else activity.getString(R.string.settings_messenger_change, name)
        val instagramName = folders.instagramTree?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
        instagram.text = if (instagramName.isNullOrBlank()) activity.getString(R.string.settings_instagram_choose)
            else activity.getString(R.string.settings_instagram_change, instagramName)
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
