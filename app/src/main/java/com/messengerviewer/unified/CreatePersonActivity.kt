package com.messengerviewer.unified

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityCreatePersonBinding
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class CreatePersonActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCreatePersonBinding
    private var waUri: String? = null
    private var waFolderUri: String? = null
    private var waMediaFolderUri: String? = null
    private var msgrUri: String? = null
    private var msgrFolderUri: String? = null
    private var msgrMediaFolderUri: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCreatePersonBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setTitle(R.string.person_new)

        binding.btnSelectWA.setOnClickListener { pickFile(RC_WA, "text/plain") }
        binding.btnSelectWAFolder.setOnClickListener { pickFolder(RC_WA_FOLDER) }
        binding.btnSelectWAMediaFolder.setOnClickListener { pickFolder(RC_WA_MEDIA_FOLDER) }
        binding.btnSelectMessenger.setOnClickListener { pickFile(RC_MSN, "application/json") }
        binding.btnSelectMSNFolder.setOnClickListener { pickFolder(RC_MSN_FOLDER) }
        binding.btnSelectMSNMediaFolder.setOnClickListener { pickFolder(RC_MSN_MEDIA_FOLDER) }
        binding.btnSave.setOnClickListener { save() }
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }

    private fun pickFile(requestCode: Int, mimeType: String) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, requestCode)
    }

    private fun pickFolder(requestCode: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, requestCode)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return

        persistReadPermission(data, uri)
        when (requestCode) {
            RC_WA -> {
                waUri = uri.toString()
                binding.tvWAStatus.text = displayName(uri)
            }
            RC_WA_FOLDER -> {
                waFolderUri = uri.toString()
                binding.tvWAFolderStatus.text = displayName(uri)
            }
            RC_WA_MEDIA_FOLDER -> {
                waMediaFolderUri = uri.toString()
                binding.tvWAMediaFolderStatus.text = displayName(uri)
            }
            RC_MSN -> {
                msgrUri = uri.toString()
                binding.tvFBStatus.text = displayName(uri)
            }
            RC_MSN_FOLDER -> {
                msgrFolderUri = uri.toString()
                binding.tvFBFolderStatus.text = displayName(uri)
            }
            RC_MSN_MEDIA_FOLDER -> {
                msgrMediaFolderUri = uri.toString()
                binding.tvFBMediaFolderStatus.text = displayName(uri)
            }
        }
    }

    private fun save() {
        val name = binding.etName.text?.toString()?.trim()
        if (name.isNullOrEmpty()) {
            Toast.makeText(this, "Enter a display name", Toast.LENGTH_SHORT).show()
            return
        }
        if (waUri == null && msgrUri == null) {
            Toast.makeText(this, "Link at least one platform", Toast.LENGTH_SHORT).show()
            return
        }
        PersonProfileStore.save(this, PersonProfile(
            displayName = name,
            whatsappFileUri = waUri,
            whatsappFolderUri = waFolderUri,
            whatsappMediaFolderUri = waMediaFolderUri,
            messengerFileUri = msgrUri,
            messengerFolderUri = msgrFolderUri,
            messengerMediaFolderUri = msgrMediaFolderUri
        ))
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun persistReadPermission(data: Intent, uri: Uri) {
        val flags = data.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                if (flags != 0) flags else Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
            Toast.makeText(this, "Could not keep folder access. Please reselect if media is missing.", Toast.LENGTH_LONG).show()
        }
    }

    private fun displayName(uri: Uri): String {
        val raw = uri.lastPathSegment ?: uri.toString()
        val cleaned = raw.substringAfterLast('/').substringAfterLast(':')
        return try {
            URLDecoder.decode(cleaned, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            cleaned
        }
    }

    companion object {
        private const val RC_WA = 2001
        private const val RC_WA_FOLDER = 2002
        private const val RC_MSN = 2003
        private const val RC_MSN_FOLDER = 2004
        private const val RC_WA_MEDIA_FOLDER = 2005
        private const val RC_MSN_MEDIA_FOLDER = 2006
    }
}
