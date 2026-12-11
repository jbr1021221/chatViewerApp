package com.messengerviewer.unified

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityCreatePersonBinding
import java.util.Locale

class CreatePersonActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCreatePersonBinding
    private var waUri: Uri? = null
    private var waFolderUri: Uri? = null
    private var waMediaFolderUri: Uri? = null
    private var msgrUri: Uri? = null
    private var msgrFolderUri: Uri? = null
    private var msgrMediaFolderUri: Uri? = null

    private val pickExport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            when (displayName(uri).substringAfterLast('.').lowercase(Locale.ROOT)) {
                "txt" -> if (keepAccess(uri)) waUri = uri
                "json" -> if (keepAccess(uri)) msgrUri = uri
                else -> Toast.makeText(this, R.string.person_export_type_error, Toast.LENGTH_SHORT).show()
            }
            refreshSources()
        }
    }

    private val pickWaFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && keepAccess(uri)) waFolderUri = uri
        refreshSources()
    }

    private val pickWaMedia = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && keepAccess(uri)) waMediaFolderUri = uri
        refreshSources()
    }

    private val pickMessengerFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && keepAccess(uri)) msgrFolderUri = uri
        refreshSources()
    }

    private val pickMessengerMedia = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && keepAccess(uri)) msgrMediaFolderUri = uri
        refreshSources()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCreatePersonBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setTitle(R.string.person_new)

        fun restore(key: String) = savedInstanceState?.getString(key)?.let(Uri::parse)
        waUri = restore("wa")
        waFolderUri = restore("wa_folder")
        waMediaFolderUri = restore("wa_media")
        msgrUri = restore("messenger")
        msgrFolderUri = restore("messenger_folder")
        msgrMediaFolderUri = restore("messenger_media")
        binding.optionalFolders.isVisible = savedInstanceState?.getBoolean("media_open") == true

        binding.btnChooseExport.setOnClickListener {
            pickExport.launch(arrayOf("text/plain", "application/json", "application/octet-stream"))
        }
        binding.btnAddPlatform.setOnClickListener {
            val mime = if (waUri == null) arrayOf("text/plain") else arrayOf("application/json", "application/octet-stream")
            pickExport.launch(mime)
        }
        binding.btnOptionalMedia.setOnClickListener {
            binding.optionalFolders.isVisible = !binding.optionalFolders.isVisible
        }
        binding.btnSelectWaFolder.setOnClickListener { pickWaFolder.launch(waFolderUri) }
        binding.btnSelectWaMediaFolder.setOnClickListener { pickWaMedia.launch(waMediaFolderUri) }
        binding.btnSelectMessengerFolder.setOnClickListener { pickMessengerFolder.launch(msgrFolderUri) }
        binding.btnSelectMessengerMediaFolder.setOnClickListener { pickMessengerMedia.launch(msgrMediaFolderUri) }
        binding.btnSave.setOnClickListener { save() }
        refreshSources()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("wa", waUri?.toString())
        outState.putString("wa_folder", waFolderUri?.toString())
        outState.putString("wa_media", waMediaFolderUri?.toString())
        outState.putString("messenger", msgrUri?.toString())
        outState.putString("messenger_folder", msgrFolderUri?.toString())
        outState.putString("messenger_media", msgrMediaFolderUri?.toString())
        outState.putBoolean("media_open", binding.optionalFolders.isVisible)
        super.onSaveInstanceState(outState)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun refreshSources() {
        val fileNames = listOfNotNull(waUri, msgrUri).map(::displayName)
        binding.selectedFiles.isVisible = fileNames.isNotEmpty()
        binding.tvSelectedFiles.text = fileNames.joinToString("\n")
        binding.btnAddPlatform.isVisible = fileNames.size == 1
        binding.btnChooseExport.setText(if (fileNames.isEmpty()) R.string.person_choose_export else R.string.person_choose_replacement)
        binding.waMediaOptions.isVisible = waUri != null
        binding.messengerMediaOptions.isVisible = msgrUri != null
        binding.btnOptionalMedia.isVisible = fileNames.isNotEmpty()
        binding.tvWaFolder.text = waFolderUri?.let(::displayName)
        binding.tvWaExtra.text = waMediaFolderUri?.let(::displayName)
        binding.tvMessengerFolder.text = msgrFolderUri?.let(::displayName)
        binding.tvMessengerExtra.text = msgrMediaFolderUri?.let(::displayName)
    }

    private fun save() {
        val name = binding.etName.text?.toString()?.trim().orEmpty()
        if (name.isEmpty()) {
            binding.personName.error = getString(R.string.person_name_required)
            return
        }
        if (waUri == null && msgrUri == null) {
            Toast.makeText(this, R.string.person_export_type_error, Toast.LENGTH_SHORT).show()
            return
        }
        PersonProfileStore.save(this, PersonProfile(
            displayName = name,
            whatsappFileUri = waUri?.toString(),
            whatsappFolderUri = waFolderUri?.toString(),
            whatsappMediaFolderUri = waMediaFolderUri?.toString(),
            messengerFileUri = msgrUri?.toString(),
            messengerFolderUri = msgrFolderUri?.toString(),
            messengerMediaFolderUri = msgrMediaFolderUri?.toString()
        ))
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun keepAccess(uri: Uri): Boolean {
        return try {
            contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.person_keep_access_error, Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun displayName(uri: Uri): String {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':').orEmpty()
    }
}
