package com.messengerviewer

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setTitle(R.string.archive_settings)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val prefs = getSharedPreferences("settings", 0)
        setupChatStyle()

        // Hide sender name in chat bubbles
        val switchHideSender = findViewById<Switch>(R.id.switchHideSenderName)
        switchHideSender.isChecked = prefs.getBoolean("hide_sender_name", false)
        switchHideSender.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("hide_sender_name", checked).apply()
        }

        // Hide participant name in toolbar
        val switchHideParticipant = findViewById<Switch>(R.id.switchHideParticipantName)
        switchHideParticipant.isChecked = prefs.getBoolean("hide_participant_name", false)
        switchHideParticipant.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("hide_participant_name", checked).apply()
        }
        // Wallpaper logic
        val tvStatus = findViewById<TextView>(R.id.tvWallpaperStatus)
        val btnReset = findViewById<android.widget.Button>(R.id.btnResetWallpaper)
        val layoutWallpaper = findViewById<LinearLayout>(R.id.layoutWallpaper)

        fun updateWallpaperStatus() {
            val hasCustom = prefs.getBoolean("has_custom_wallpaper", false)
            tvStatus.text = if (hasCustom) "Custom Image" else "Default (Theme)"
            btnReset.visibility = if (hasCustom) View.VISIBLE else View.GONE
        }

        updateWallpaperStatus()

        val pickWallpaper = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let {
                try {
                    val inputStream = contentResolver.openInputStream(it)
                    val file = File(filesDir, "chat_wallpaper.jpg")
                    val outputStream = FileOutputStream(file)
                    inputStream?.copyTo(outputStream)
                    inputStream?.close()
                    outputStream.close()
                    
                    prefs.edit().putBoolean("has_custom_wallpaper", true).apply()
                    updateWallpaperStatus()
                } catch (e: Exception) {
                    android.widget.Toast.makeText(this, "Failed to set wallpaper", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }

        layoutWallpaper.setOnClickListener {
            pickWallpaper.launch("image/*")
        }

        btnReset.setOnClickListener {
            prefs.edit().putBoolean("has_custom_wallpaper", false).apply()
            updateWallpaperStatus()
        }

        setupAppearance()
    }

    private fun setupAppearance() {
        val label = findViewById<TextView>(R.id.tvThemeLabel)
        label.setText(AppearancePreference.read(this).label)
        findViewById<View>(R.id.layoutThemeToggle).setOnClickListener {
            val options = AppearancePreference.entries
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.archive_theme)
                .setSingleChoiceItems(
                    options.map { getString(it.label) }.toTypedArray(),
                    AppearancePreference.read(this).ordinal
                ) { dialog, which ->
                    dialog.dismiss()
                    options[which].apply(this)
                    label.setText(options[which].label)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun setupChatStyle() {
        val label = findViewById<TextView>(R.id.tvChatStyle)
        label.setText(ChatStylePreference.read(this).label)
        findViewById<View>(R.id.layoutChatStyle).setOnClickListener {
            val options = ChatStylePreference.entries
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.chat_style)
                .setSingleChoiceItems(
                    options.map { getString(it.label) }.toTypedArray(),
                    ChatStylePreference.read(this).ordinal
                ) { dialog, which ->
                    val selection = options[which]
                    selection.save(this)
                    label.setText(selection.label)
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
}
