package com.messengerviewer

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.messengerviewer.databinding.ActivityPlatformHomeBinding
import com.messengerviewer.unified.UnifiedPersonListActivity
import com.messengerviewer.whatsapp.WhatsAppConversationListActivity

class PlatformHomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlatformHomeBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlatformHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = "MessengerViewer"

        applyTheme()

        binding.cardMessenger.setOnClickListener {
            startActivity(Intent(this, ConversationListActivity::class.java))
        }

        binding.cardWhatsApp.setOnClickListener {
            startActivity(Intent(this, WhatsAppConversationListActivity::class.java))
        }

        binding.cardUnified.setOnClickListener {
            startActivity(Intent(this, UnifiedPersonListActivity::class.java))
        }

        binding.cardMore.setOnClickListener {
            Toast.makeText(this, "More platforms coming soon", Toast.LENGTH_SHORT).show()
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun applyTheme() {
        val theme = ThemeHelper.getTheme(this)
        ThemeHelper.applyStatusBar(window, theme)
        binding.root.setBackgroundColor(ThemeHelper.bg(theme))
        binding.toolbar.setBackgroundColor(ThemeHelper.toolbarBg(theme))
        binding.tvSubtitle.setTextColor(ThemeHelper.textSecondary(theme))
        binding.tvMessengerLabel.setTextColor(ThemeHelper.textPrimary(theme))
        binding.tvWhatsAppLabel.setTextColor(ThemeHelper.textPrimary(theme))
        binding.tvMoreLabel.setTextColor(ThemeHelper.textSecondary(theme))
        binding.tvMessengerDesc.setTextColor(ThemeHelper.textSecondary(theme))
        binding.tvWhatsAppDesc.setTextColor(ThemeHelper.textSecondary(theme))
        binding.tvMoreDesc.setTextColor(ThemeHelper.textSecondary(theme))
        listOf(binding.cardMessenger, binding.cardWhatsApp, binding.cardUnified, binding.cardMore).forEach {
            it.setCardBackgroundColor(ThemeHelper.surface(theme))
        }
        binding.tvUnifiedLabel.setTextColor(ThemeHelper.textPrimary(theme))
        binding.tvUnifiedDesc.setTextColor(ThemeHelper.textSecondary(theme))
    }
}
