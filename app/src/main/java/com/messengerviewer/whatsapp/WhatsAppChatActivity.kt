package com.messengerviewer.whatsapp

import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.messengerviewer.ListLoadingState
import com.messengerviewer.SettingsActivity
import com.messengerviewer.ThemeHelper
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.showArchiveDatePicker
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityWhatsappChatBinding

class WhatsAppChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWhatsappChatBinding
    private lateinit var displayedChatStyle: ChatStylePreference
    val viewModel: WhatsAppViewModel by viewModels()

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
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        displayedChatStyle = ChatStylePreference.read(this)
        ThemeHelper.applyStatusBar(window, ThemeHelper.getTheme(this))

        val fileUri = Uri.parse(intent.getStringExtra("file_uri"))
        val folderUriStr = intent.getStringExtra("folder_uri") ?: ""
        val folderUri: Uri? = if (folderUriStr.isNotEmpty()) Uri.parse(folderUriStr) else null
        val contactName = intent.getStringExtra("contact_name") ?: "Chat"
        val ownerName = intent.getStringExtra("owner_name") ?: ""

        // Wire up custom toolbar views
        binding.tvToolbarName.text = contactName
        binding.tvToolbarSub.text = ""
        binding.tvToolbarAvatar.text =
            contactName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        (binding.tvToolbarAvatar.background.mutate() as? GradientDrawable)
            ?.setColor(avatarColorFor(contactName))

        viewModel.setOwnerName(ownerName)
        viewModel.loadConversation(this, fileUri, folderUri)

        viewModel.conversation.observe(this) { conv ->
            if (conv != null) {
                val count = conv.messages.count { !it.isSystem }
                binding.tvToolbarSub.text = "$count messages"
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
        val conv = viewModel.conversation.value ?: return
        if (conv.participants.isEmpty()) return

        val input = EditText(this).apply {
            hint = "Your name as shown in the chat"
            setText(conv.participants.firstOrNull() ?: "")
            setPadding(48, 24, 48, 24)
        }

        AlertDialog.Builder(this)
            .setTitle("Who are you in this chat?")
            .setMessage("Enter your name so sent/received messages display correctly.")
            .setView(input)
            .setPositiveButton("Set") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) viewModel.setOwnerName(name)
            }
            .setNegativeButton("Skip", null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_wa_chat, menu)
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
            R.id.action_wa_jump_date -> {
                val timestamps = viewModel.conversation.value?.messages.orEmpty().map { it.timestamp }
                showArchiveDatePicker(this, timestamps) { chat?.jumpToTimestamp(it) }
                true
            }
            R.id.action_wa_settings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.stopAudio()
    }
}
