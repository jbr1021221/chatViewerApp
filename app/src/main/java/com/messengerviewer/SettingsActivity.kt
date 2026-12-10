package com.messengerviewer

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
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
        supportActionBar?.title = "Settings"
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

        // UI Theme toggle
        var currentTheme = ThemeHelper.getTheme(this)
        val layoutThemeToggle = findViewById<LinearLayout>(R.id.layoutThemeToggle)
        updateThemeLabel(currentTheme)
        
        layoutThemeToggle.setOnClickListener {
            currentTheme = (currentTheme + 1) % 4
            prefs.edit().putInt("selected_theme", currentTheme)
                 .putBoolean("use_modern_ui", currentTheme == ThemeHelper.THEME_AURORA || currentTheme == ThemeHelper.THEME_MODERN_DARK)
                 .apply()
            updateThemeLabel(currentTheme)
            applyTheme(currentTheme)
        }

        // Apply theme to the Settings screen itself
        applyTheme(currentTheme)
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

    private fun updateThemeLabel(theme: Int) {
        val tv = findViewById<TextView>(R.id.tvThemeLabel)
        val (name, color) = when(theme) {
            ThemeHelper.THEME_AURORA -> "Aurora — dark violet" to "#A78BFA"
            ThemeHelper.THEME_MODERN_LIGHT -> "Modern — sleek light" to "#0284C7"
            ThemeHelper.THEME_MODERN_DARK -> "Modern — AMOLED dark" to "#0A84FF"
            else -> "UIlily — classic rose" to "#900C3F"
        }
        tv.text = name
        tv.setTextColor(Color.parseColor(color))
    }

    private fun applyTheme(theme: Int) {
        ThemeHelper.applyStatusBar(window, theme)
        // Toolbar (always styled for both themes)
        supportActionBar?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(ThemeHelper.toolbarBg(theme))
        )

        // Walk the layout tree and apply theme colors
        val rootContent = window.decorView.findViewById<ViewGroup>(android.R.id.content)
        colorViewGroup(
            vg = rootContent,
            bg = ThemeHelper.bg(theme),
            surface = ThemeHelper.surface(theme),
            primary = ThemeHelper.primary(theme),
            textPrimary = ThemeHelper.textPrimary(theme),
            textSecondary = ThemeHelper.textSecondary(theme),
            divider = ThemeHelper.divider(theme),
            theme = theme
        )
    }

    /**
     * Recursively walks the view hierarchy and applies theme colors.
     * Works for all 4 themes.
     */
    private fun colorViewGroup(
        vg: ViewGroup?,
        bg: Int, surface: Int, primary: Int,
        textPrimary: Int, textSecondary: Int, divider: Int,
        theme: Int
    ) {
        if (vg == null) return
        for (i in 0 until vg.childCount) {
            val child = vg.getChildAt(i)
            when {
                // ScrollView → bg color
                child is ScrollView -> {
                    child.setBackgroundColor(bg)
                    colorViewGroup(child, bg, surface, primary, textPrimary, textSecondary, divider, theme)
                }
                // Card-row LinearLayout (originally white) → surface color
                child is LinearLayout && child.background?.let { d ->
                    d is android.graphics.drawable.ColorDrawable && d.color == Color.WHITE
                } == true -> {
                    child.setBackgroundColor(surface)
                    colorViewGroup(child, bg, surface, primary, textPrimary, textSecondary, divider, theme)
                }
                // Thin divider line
                child is View && child !is ViewGroup && child.layoutParams?.height == 1 -> {
                    child.setBackgroundColor(divider)
                }
                child is TextView -> {
                    val text = child.text?.toString() ?: ""
                    when {
                        // Section header labels (short ALLCAPS)
                        text.all { it.isUpperCase() || it.isWhitespace() } && text.length < 20 && text.isNotEmpty() ->
                            child.setTextColor(primary)
                        // Setting title (bold, ≥15sp)
                        child.textSize >= 15f && child.typeface?.isBold == true ->
                            child.setTextColor(textPrimary)
                        // Description / hint (< 14sp)
                        child.textSize < 14f ->
                            child.setTextColor(textSecondary)
                        else ->
                            child.setTextColor(textPrimary)
                    }
                }
                child is Switch -> {
                    child.thumbTintList = ThemeHelper.tint(primary)
                }
                child is ViewGroup -> {
                    val childBg = child.background as? android.graphics.drawable.ColorDrawable
                    if (childBg == null || childBg.color == Color.WHITE ||
                        childBg.color == Color.parseColor("#F5F5F5")) {
                        child.setBackgroundColor(
                            if (child is LinearLayout && child.childCount > 1) surface else bg
                        )
                    }
                    colorViewGroup(child, bg, surface, primary, textPrimary, textSecondary, divider, theme)
                }
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
}