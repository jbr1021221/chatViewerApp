package com.messengerviewer

import android.content.Intent
import android.os.Bundle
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
        supportActionBar?.setTitle(R.string.archive_home)

        window.statusBarColor = getColor(R.color.chat_msg_header)

        binding.cardMessenger.setOnClickListener {
            startActivity(Intent(this, ConversationListActivity::class.java))
        }

        binding.cardWhatsApp.setOnClickListener {
            startActivity(Intent(this, WhatsAppConversationListActivity::class.java))
        }

        binding.cardInstagram.setOnClickListener {
            startActivity(Intent(this, ConversationListActivity::class.java).putExtra(EXTRA_INSTAGRAM_ARCHIVE, true))
        }

        binding.cardUnified.setOnClickListener {
            startActivity(Intent(this, UnifiedPersonListActivity::class.java))
        }
        binding.btnCombineChats.setOnClickListener { binding.cardUnified.performClick() }
        binding.btnLibrary.setOnClickListener {
            startActivity(Intent(this, com.messengerviewer.library.LibraryActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }
}
