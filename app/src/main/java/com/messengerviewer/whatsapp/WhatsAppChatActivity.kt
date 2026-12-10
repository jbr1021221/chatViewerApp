package com.messengerviewer.whatsapp

import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.messengerviewer.ListLoadingState
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityWhatsappChatBinding

class WhatsAppChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWhatsappChatBinding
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

        window.statusBarColor = android.graphics.Color.parseColor("#075E54")

        val fileUri = Uri.parse(intent.getStringExtra("file_uri"))
        val folderUriStr = intent.getStringExtra("folder_uri") ?: ""
        val folderUri: Uri? = if (folderUriStr.isNotEmpty()) Uri.parse(folderUriStr) else null
        val contactName = intent.getStringExtra("contact_name") ?: "Chat"
        val ownerName = intent.getStringExtra("owner_name") ?: ""

        // Wire up custom toolbar views
        binding.tvToolbarName.text = contactName
        binding.tvToolbarSub.text = "tap here for contact info"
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

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { onBackPressed(); return true }
        return super.onOptionsItemSelected(item)
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.stopAudio()
    }
}
