package com.messengerviewer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.materialswitch.MaterialSwitch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButtonToggleGroup
import android.widget.RadioGroup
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
        val switchHideSender = findViewById<MaterialSwitch>(R.id.switchHideSenderName)
        switchHideSender.isChecked = prefs.getBoolean("hide_sender_name", false)
        switchHideSender.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("hide_sender_name", checked).apply()
        }

        // Hide participant name in toolbar
        val switchHideParticipant = findViewById<MaterialSwitch>(R.id.switchHideParticipantName)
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
        setupSystemSettings()
        FolderSettings(this)
    }

    private fun setupSystemSettings() {
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        findViewById<TextView>(R.id.appVersion).text =
            getString(R.string.settings_version, getString(R.string.app_name), version)
        findViewById<View>(R.id.androidSettings).setOnClickListener {
            val uri = Uri.fromParts("package", packageName, null)
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.settings_android_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun setupAppearance() {
        val themes = mapOf(R.id.themeSystem to AppearancePreference.SYSTEM,
            R.id.themeLight to AppearancePreference.LIGHT, R.id.themeDark to AppearancePreference.DARK)
        val group = findViewById<MaterialButtonToggleGroup>(R.id.themeChoices)
        group.check(themes.entries.first { it.value == AppearancePreference.read(this) }.key)
        group.addOnButtonCheckedListener { _, id, checked ->
            if (checked) themes[id]?.apply(this)
        }
    }

    private fun setupChatStyle() {
        val styles = mapOf(R.id.styleAuto to ChatStylePreference.AUTO,
            R.id.styleWhatsApp to ChatStylePreference.WHATSAPP,
            R.id.styleMessenger to ChatStylePreference.MESSENGER,
            R.id.styleInstagram to ChatStylePreference.INSTAGRAM)
        val group = findViewById<RadioGroup>(R.id.styleChoices)
        group.check(styles.entries.first { it.value == ChatStylePreference.read(this) }.key)
        group.setOnCheckedChangeListener { _, id -> styles[id]?.save(this) }
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
}
