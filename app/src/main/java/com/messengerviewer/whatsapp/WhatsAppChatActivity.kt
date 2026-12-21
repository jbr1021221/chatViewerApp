package com.messengerviewer.whatsapp

import com.messengerviewer.measureFirstLoad
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.messengerviewer.ListLoadingState
import com.messengerviewer.SettingsActivity
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.showArchiveDatePicker
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.ChatChrome
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityWhatsappChatBinding

class WhatsAppChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWhatsappChatBinding
    private lateinit var displayedChatStyle: ChatStylePreference
    val viewModel: WhatsAppViewModel by viewModels()

    private lateinit var fileUri: Uri
    private val chatPreferences by lazy { getSharedPreferences("whatsapp_chat", MODE_PRIVATE) }
    private val pickAttachments = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder != null) {
            try {
                contentResolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                chatPreferences.edit().putString("media:$fileUri", folder.toString()).apply()
                viewModel.loadConversation(this, fileUri, folder)
            } catch (_: SecurityException) {
                Toast.makeText(this, R.string.person_keep_access_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        private val AVATAR_COLORS = intArrayOf(
            0xFFE57373.toInt(), 0xFFBA68C8.toInt(), 0xFF64B5F6.toInt(),
            0xFF4DB6AC.toInt(), 0xFF81C784.toInt(), 0xFFFFB74D.toInt(),
            0xFFFF8A65.toInt(), 0xFF90A4AE.toInt(), 0xFFF06292.toInt(),
            0xFF4FC3F7.toInt(), 0xFFCE93D8.toInt(), 0xFF80CBC4.toInt()
        )

        fun avatarColorFor(name: String) =
            AVATAR_COLORS[Math.abs(name.hashCode()) % AVATAR_COLORS.size]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWhatsappChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        measureFirstLoad(viewModel.loadingState, ListLoadingState.SUCCESS)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        displayedChatStyle = ChatStylePreference.read(this)
        val chrome = ChatChrome(this, displayedChatStyle.forSource(ChatPlatform.WHATSAPP))
        chrome.toolbar(this, binding.toolbar)
        binding.tvToolbarName.setTextColor(chrome.title)
        binding.tvToolbarSub.setTextColor(chrome.subtitle)
        binding.tvToolbarSub.visibility = if (chrome.showsSubtitle) android.view.View.VISIBLE else android.view.View.GONE
        fileUri = intent.getStringExtra("file_uri")?.let(Uri::parse) ?: run { finish(); return }
        val folder = (chatPreferences.getString("media:$fileUri", null) ?: intent.getStringExtra("folder_uri"))
            ?.takeIf { it.isNotEmpty() }?.let(Uri::parse)
        val contactName = intent.getStringExtra("contact_name") ?: getString(R.string.archive_conversation)
        val ownerName = chatPreferences.getString("owner:$fileUri", null) ?: intent.getStringExtra("owner_name").orEmpty()

        // Wire up custom toolbar views
        binding.tvToolbarName.text = contactName
        binding.tvToolbarSub.text = ""
        if (chrome.isWhatsApp) {
            binding.tvToolbarAvatar.text = null
            binding.tvToolbarAvatar.background = chrome.avatar(contactName)
        } else {
            binding.tvToolbarAvatar.text =
                contactName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
            (binding.tvToolbarAvatar.background.mutate() as? GradientDrawable)
                ?.setColor(avatarColorFor(contactName))
        }

        if (viewModel.loadingState.value == ListLoadingState.IDLE) {
            viewModel.setOwnerName(ownerName)
            viewModel.loadConversation(this, fileUri, folder)
        }

        viewModel.conversation.observe(this) { conv ->
            if (conv != null) {
                val count = conv.messages.count { !it.isSystem }
                binding.tvToolbarSub.text = resources.getQuantityString(R.plurals.archived_message_count, count, count)
            }
        }

        viewModel.loadingState.observe(this) { state ->
            if (state == ListLoadingState.SUCCESS && viewModel.ownerName.value.isNullOrEmpty()) {
                promptForMyName()
            }
        }

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, WhatsAppChatFragment())
                .commit()
        }
    }

    private fun promptForMyName() {
        val participants = viewModel.conversation.value?.participants.orEmpty()
        if (participants.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(R.string.whatsapp_owner_title)
            .setSingleChoiceItems(participants.toTypedArray(), participants.indexOf(viewModel.ownerName.value)) { dialog, index ->
                val owner = participants[index]
                chatPreferences.edit().putString("owner:$fileUri", owner).apply()
                viewModel.setOwnerName(owner)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    internal fun linkAttachmentFolder() = pickAttachments.launch(viewModel.folderUri.value)

    internal fun showJumpToDate() {
        val chat = supportFragmentManager.findFragmentById(R.id.fragmentContainer) as? WhatsAppChatFragment
        val timestamps = viewModel.conversation.value?.messages.orEmpty().map { it.timestamp }
        showArchiveDatePicker(this, timestamps) { chat?.jumpToTimestamp(it) }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_wa_chat, menu)
        ChatChrome(this, displayedChatStyle.forSource(ChatPlatform.WHATSAPP)).addCallDecorations(menu)
        return true
    }

    override fun onResume() {
        super.onResume()
        if (ChatStylePreference.read(this) != displayedChatStyle) recreate()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val chat = supportFragmentManager.findFragmentById(R.id.fragmentContainer) as? WhatsAppChatFragment
        return when (item.itemId) {
            android.R.id.home -> { finish(); true }
            R.id.action_wa_chat_search -> { chat?.focusSearch(); true }
            R.id.action_wa_jump_date -> { showJumpToDate(); true }
            R.id.action_wa_link_media -> { linkAttachmentFolder(); true }
            R.id.action_wa_choose_owner -> { promptForMyName(); true }
            R.id.action_wa_settings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.stopAudio()
    }
}
