package com.messengerviewer.unified

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.messengerviewer.R
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class EditPersonActivity : AppCompatActivity() {

    private var profileId: String = ""
    private var profile: PersonProfile? = null

    // status text views
    private lateinit var tvWAChatStatus: TextView
    private lateinit var tvWAChatFolderStatus: TextView
    private lateinit var tvWAMediaStatus: TextView
    private lateinit var tvFBChatStatus: TextView
    private lateinit var tvFBChatFolderStatus: TextView
    private lateinit var tvFBMediaStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit_person)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        profileId = intent.getStringExtra(EXTRA_PROFILE_ID) ?: run { finish(); return }
        profile = PersonProfileStore.getAll(this).find { it.id == profileId }
            ?: run { finish(); return }

        supportActionBar?.setTitle(R.string.person_edit)
        val displayName = findViewById<EditText>(R.id.editDisplayName)
        displayName.setText(profile?.displayName)
        findViewById<Button>(R.id.saveDisplayName).setOnClickListener {
            val name = displayName.text.toString().trim()
            if (name.isEmpty()) displayName.error = getString(R.string.person_name_required)
            else mutate { copy(displayName = name) }
        }

        tvWAChatStatus = findViewById(R.id.tvWAChatStatus)
        tvWAChatFolderStatus = findViewById(R.id.tvWAChatFolderStatus)
        tvWAMediaStatus = findViewById(R.id.tvWAMediaStatus)
        tvFBChatStatus = findViewById(R.id.tvFBChatStatus)
        tvFBChatFolderStatus = findViewById(R.id.tvFBChatFolderStatus)
        tvFBMediaStatus = findViewById(R.id.tvFBMediaStatus)

        refreshUI()
        setupClickListeners()
    }

    private fun refreshUI() {
        val p = profile ?: return

        // WA chat file
        tvWAChatStatus.text = p.whatsappFileUri
            ?.let { displayName(it) }
            ?.let { "✓ $it" } ?: "Not linked"
        tvWAChatStatus.setTextColor(
            if (p.whatsappFileUri != null) getColor(R.color.inbox_whatsapp_action) else getColor(R.color.chat_msg_on_surface_muted))
        findViewById<Button>(R.id.btnWAChangeChat).text =
            if (p.whatsappFileUri == null) "Add File" else "Change File"

        // WA chat media folder
        tvWAChatFolderStatus.text = p.whatsappFolderUri
            ?.let { displayName(it) }
            ?.let { "✓ $it" } ?: "Not linked (optional)"
        tvWAChatFolderStatus.setTextColor(
            if (p.whatsappFolderUri != null) getColor(R.color.inbox_whatsapp_action) else getColor(R.color.chat_msg_on_surface_muted))

        // WA dedicated media folder
        tvWAMediaStatus.text = p.whatsappMediaFolderUri
            ?.let { displayName(it) }
            ?.let { "✓ $it" } ?: "Not linked (optional)"
        tvWAMediaStatus.setTextColor(
            if (p.whatsappMediaFolderUri != null) getColor(R.color.inbox_whatsapp_action) else getColor(R.color.chat_msg_on_surface_muted))

        // Messenger chat file
        tvFBChatStatus.text = p.messengerFileUri
            ?.let { displayName(it) }
            ?.let { "✓ $it" } ?: "Not linked"
        tvFBChatStatus.setTextColor(
            if (p.messengerFileUri != null) getColor(R.color.inbox_messenger_action) else getColor(R.color.chat_msg_on_surface_muted))
        findViewById<Button>(R.id.btnFBChangeChat).text =
            if (p.messengerFileUri == null) "Add File" else "Change File"

        // Messenger chat media folder
        tvFBChatFolderStatus.text = p.messengerFolderUri
            ?.let { displayName(it) }
            ?.let { "✓ $it" } ?: "Not linked (optional)"
        tvFBChatFolderStatus.setTextColor(
            if (p.messengerFolderUri != null) getColor(R.color.inbox_messenger_action) else getColor(R.color.chat_msg_on_surface_muted))

        // Messenger dedicated media folder
        tvFBMediaStatus.text = p.messengerMediaFolderUri
            ?.let { displayName(it) }
            ?.let { "✓ $it" } ?: "Not linked (optional)"
        tvFBMediaStatus.setTextColor(
            if (p.messengerMediaFolderUri != null) getColor(R.color.inbox_messenger_action) else getColor(R.color.chat_msg_on_surface_muted))
    }

    private fun setupClickListeners() {
        // WA chat file
        findViewById<Button>(R.id.btnWAChangeChat).setOnClickListener {
            pickFile(RC_WA_CHAT, "text/plain")
        }
        findViewById<Button>(R.id.btnWARemoveChat).setOnClickListener {
            confirmRemove("Remove WhatsApp source?") {
                mutate {
                    copy(
                        whatsappFileUri = null,
                        whatsappFolderUri = null,
                        whatsappMediaFolderUri = null
                    )
                }
            }
        }

        // WA chat media folder
        findViewById<Button>(R.id.btnWAChangeChatFolder).setOnClickListener {
            pickFolder(RC_WA_CHAT_FOLDER)
        }
        findViewById<Button>(R.id.btnWARemoveChatFolder).setOnClickListener {
            confirmRemove("Remove WhatsApp chat media folder?") {
                mutate { copy(whatsappFolderUri = null) }
            }
        }

        // WA dedicated media folder
        findViewById<Button>(R.id.btnWAAddMedia).setOnClickListener {
            pickFolder(RC_WA_MEDIA_FOLDER)
        }
        findViewById<Button>(R.id.btnWARemoveMedia).setOnClickListener {
            confirmRemove("Remove WhatsApp extra media folder?") {
                mutate { copy(whatsappMediaFolderUri = null) }
            }
        }

        // Messenger chat file
        findViewById<Button>(R.id.btnFBChangeChat).setOnClickListener {
            pickFile(RC_FB_CHAT, "application/json")
        }
        findViewById<Button>(R.id.btnFBRemoveChat).setOnClickListener {
            confirmRemove("Remove Messenger source?") {
                mutate {
                    copy(
                        messengerFileUri = null,
                        messengerFolderUri = null,
                        messengerMediaFolderUri = null
                    )
                }
            }
        }

        // Messenger chat media folder
        findViewById<Button>(R.id.btnFBChangeChatFolder).setOnClickListener {
            pickFolder(RC_FB_CHAT_FOLDER)
        }
        findViewById<Button>(R.id.btnFBRemoveChatFolder).setOnClickListener {
            confirmRemove("Remove Messenger chat media folder?") {
                mutate { copy(messengerFolderUri = null) }
            }
        }

        // Messenger dedicated media folder
        findViewById<Button>(R.id.btnFBAddMedia).setOnClickListener {
            pickFolder(RC_FB_MEDIA_FOLDER)
        }
        findViewById<Button>(R.id.btnFBRemoveMedia).setOnClickListener {
            confirmRemove("Remove Messenger extra media folder?") {
                mutate { copy(messengerMediaFolderUri = null) }
            }
        }

        // Delete profile
        findViewById<Button>(R.id.btnDeleteProfile).setOnClickListener {
            confirmRemove(
                "Delete '${profile?.displayName}' profile?",
                "This removes the profile but NOT your files."
            ) {
                PersonProfileStore.delete(this, profileId)
                finish()
            }
        }
    }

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
        val uriStr = uri.toString()

        when (requestCode) {
            RC_WA_CHAT -> {
                mutate { copy(whatsappFileUri = uriStr) }
                Toast.makeText(this, "WhatsApp chat file updated", Toast.LENGTH_SHORT).show()
            }
            RC_WA_CHAT_FOLDER -> {
                mutate { copy(whatsappFolderUri = uriStr) }
                Toast.makeText(this, "WhatsApp chat folder updated", Toast.LENGTH_SHORT).show()
            }
            RC_WA_MEDIA_FOLDER -> {
                mutate { copy(whatsappMediaFolderUri = uriStr) }
                Toast.makeText(this, "WhatsApp media folder linked", Toast.LENGTH_SHORT).show()
            }
            RC_FB_CHAT -> {
                mutate { copy(messengerFileUri = uriStr) }
                Toast.makeText(this, "Messenger chat file updated", Toast.LENGTH_SHORT).show()
            }
            RC_FB_CHAT_FOLDER -> {
                mutate { copy(messengerFolderUri = uriStr) }
                Toast.makeText(this, "Messenger chat folder updated", Toast.LENGTH_SHORT).show()
            }
            RC_FB_MEDIA_FOLDER -> {
                mutate { copy(messengerMediaFolderUri = uriStr) }
                Toast.makeText(this, "Messenger media folder linked", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun mutate(block: PersonProfile.() -> PersonProfile) {
        val updated = profile?.block() ?: return
        profile = updated
        PersonProfileStore.save(this, updated)
        setResult(Activity.RESULT_OK)
        refreshUI()
    }

    private fun confirmRemove(title: String, message: String = "This cannot be undone.", onConfirm: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Remove") { _, _ -> onConfirm() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }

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

    private fun displayName(uriStr: String): String {
        val raw = Uri.parse(uriStr).lastPathSegment ?: uriStr
        val cleaned = raw.substringAfterLast('/').substringAfterLast(':')
        return try {
            URLDecoder.decode(cleaned, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            cleaned
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "extra_profile_id"
        private const val RC_WA_CHAT = 3001
        private const val RC_WA_CHAT_FOLDER = 3002
        private const val RC_WA_MEDIA_FOLDER = 3003
        private const val RC_FB_CHAT = 3004
        private const val RC_FB_CHAT_FOLDER = 3005
        private const val RC_FB_MEDIA_FOLDER = 3006
    }
}
