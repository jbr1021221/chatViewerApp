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
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.widget.TextViewCompat
import com.messengerviewer.ListLoadingState
import com.messengerviewer.SettingsActivity
import com.messengerviewer.ThemeHelper
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.showArchiveDatePicker
import com.messengerviewer.unified.ChatPlatform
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
        val theme = ThemeHelper.getTheme(this)
        val whatsAppStyle = displayedChatStyle.forSource(ChatPlatform.WHATSAPP) == ChatPlatform.WHATSAPP
        ThemeHelper.applyStatusBar(window, theme)
        if (whatsAppStyle) {
            val background = ContextCompat.getColor(this, R.color.stitch_wa_header)
            val foreground = ContextCompat.getColor(this, R.color.stitch_wa_text)
            binding.toolbar.setBackgroundColor(background)
            binding.toolbar.navigationIcon?.setTint(foreground)
            binding.tvToolbarName.setTextColor(foreground)
            binding.tvToolbarSub.setTextColor(ContextCompat.getColor(this, R.color.stitch_wa_secondary))
            TextViewCompat.setTextAppearance(binding.tvToolbarName, R.style.TextAppearance_Stitch_TitleWa)
            window.statusBarColor = background
            WindowCompat.getInsetsController(window, window.decorView)
                .isAppearanceLightStatusBars = theme != ThemeHelper.THEME_MODERN_DARK
        }

        fileUri = intent.getStringExtra("file_uri")?.let(Uri::parse) ?: run { finish(); return }
        val folder = (chatPreferences.getString("media:$fileUri", null) ?: intent.getStringExtra("folder_uri"))
            ?.takeIf { it.isNotEmpty() }?.let(Uri::parse)
        val contactName = intent.getStringExtra("contact_name") ?: getString(R.string.archive_conversation)
        val ownerName = chatPreferences.getString("owner:$fileUri", null) ?: intent.getStringExtra("owner_name").orEmpty()

        // Wire up custom toolbar views
        binding.tvToolbarName.text = contactName
        binding.tvToolbarSub.text = ""
        binding.tvToolbarAvatar.text =
            contactName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        (binding.tvToolbarAvatar.background.mutate() as? GradientDrawable)
            ?.setColor(avatarColorFor(contactName))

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
