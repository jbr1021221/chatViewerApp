package com.messengerviewer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.ActionBar

/**
 * Centralised theme helper.
 *
 * UIlily (light)  — warm rose / blush palette
 * Aurora (dark)   — deep purple / violet palette
 *
 * Call ThemeHelper.isAurora(context) to branch between the two.
 */
object ThemeHelper {

    // ── Palette: UIlily (light) ──────────────────────────────────────────────
    const val UILILY_BG           = "#F9F2F5"   // soft blush background
    const val UILILY_SURFACE      = "#FFFFFF"
    const val UILILY_SURFACE2     = "#FDF0F6"   // search/secondary
    const val UILILY_PRIMARY      = "#D81B60"   // rose pink
    const val UILILY_PRIMARY_DARK = "#880E4F"
    const val UILILY_TEXT_PRIMARY  = "#2D2428"  // warm dark grey
    const val UILILY_TEXT_SECONDARY= "#8D7882"
    const val UILILY_TEXT_HINT    = "#C4B5BC"
    const val UILILY_DIVIDER      = "#F0E4E9"
    const val UILILY_TOOLBAR      = "#D81B60"
    const val UILILY_BUBBLE_SENT  = "#D81B60"   // soft rose
    const val UILILY_BUBBLE_RECV  = "#FFFFFF"   // clean white

    // ── Palette: Aurora (dark) ───────────────────────────────────────────────
    const val AURORA_BG           = "#090712"
    const val AURORA_SURFACE      = "#110E1F"
    const val AURORA_PRIMARY      = "#7C3AED"   // vivid violet
    const val AURORA_PRIMARY_LIGHT= "#A78BFA"   // soft lavender
    const val AURORA_PRIMARY_MID  = "#6366F1"   // indigo
    const val AURORA_TEXT_PRIMARY  = "#F3EEFF"
    const val AURORA_TEXT_SECONDARY= "#94A3B8"
    const val AURORA_BUBBLE_SENT_START = "#7C3AED"
    const val AURORA_BUBBLE_SENT_END   = "#4F46E5"
    const val AURORA_BUBBLE_RECV  = "#1E1B32"

    // ── Palette: Modern Light (New) ──────────────────────────────────────────
    const val MODERN_LIGHT_BG           = "#F3F4F6"
    const val MODERN_LIGHT_SURFACE      = "#FFFFFF"
    const val MODERN_LIGHT_SURFACE2     = "#E5E7EB"
    const val MODERN_LIGHT_PRIMARY      = "#0EA5E9" // modern sky blue
    const val MODERN_LIGHT_PRIMARY_DARK = "#0284C7"
    const val MODERN_LIGHT_TEXT_PRIMARY = "#111827"
    const val MODERN_LIGHT_TEXT_SECONDARY="#6B7280"
    const val MODERN_LIGHT_TEXT_HINT    = "#9CA3AF"
    const val MODERN_LIGHT_DIVIDER      = "#D1D5DB"
    const val MODERN_LIGHT_TOOLBAR      = "#FFFFFF"
    const val MODERN_LIGHT_BUBBLE_SENT  = "#0EA5E9"
    const val MODERN_LIGHT_BUBBLE_RECV  = "#FFFFFF"

    // ── Palette: Modern Dark (New) ───────────────────────────────────────────
    const val MODERN_DARK_BG           = "#000000" // pure AMOLED black
    const val MODERN_DARK_SURFACE      = "#1C1C1E" // solid dark gray
    const val MODERN_DARK_PRIMARY      = "#0A84FF" // modern neon blue
    const val MODERN_DARK_PRIMARY_LIGHT= "#5E5CE6" 
    const val MODERN_DARK_PRIMARY_MID  = "#312E81"
    const val MODERN_DARK_TEXT_PRIMARY = "#FFFFFF"
    const val MODERN_DARK_TEXT_SECONDARY="#EBEBF5" // alpha white
    const val MODERN_DARK_TEXT_HINT    = "#8E8E93"
    const val MODERN_DARK_DIVIDER      = "#38383A"
    const val MODERN_DARK_TOOLBAR      = "#1C1C1E"
    const val MODERN_DARK_BUBBLE_SENT  = "#0A84FF"
    const val MODERN_DARK_BUBBLE_RECV  = "#2C2C2E"

    // ── Theme State Management ───────────────────────────────────────────────

    const val THEME_UILILY = 0
    const val THEME_AURORA = 1
    const val THEME_MODERN_LIGHT = 2
    const val THEME_MODERN_DARK = 3

    fun getTheme(context: Context): Int {
        val prefs = context.getSharedPreferences("settings", 0)
        // Check new property first
        val themePref = prefs.getInt("selected_theme", -1)
        if (themePref != -1) return themePref
        // Fallback to old property for backward compatibility
        return if (prefs.getBoolean("use_modern_ui", false)) THEME_AURORA else THEME_UILILY
    }

    /** 
     * Kept for backward compatibility. 
     * Treats both dark themes as "Aurora-like" (dark) for layout branches if needed.
     */
    fun isAurora(context: Context): Boolean {
        val t = getTheme(context)
        return t == THEME_AURORA || t == THEME_MODERN_DARK
    }

    /** Generates a theme-consistent avatar color based on the name */
    fun getAvatarColor(name: String, isAurora: Boolean): Int {
        val colors = if (isAurora) {
            intArrayOf(Color.parseColor("#4C1D95"), Color.parseColor("#1E3A8A"), Color.parseColor("#065F46"))
        } else {
            intArrayOf(Color.parseColor("#D81B60"), Color.parseColor("#AD1457"), Color.parseColor("#C2185B"))
        }
        return colors[Math.abs(name.hashCode()) % colors.size]
    }

    /** Background color for full screens / fragment roots */
    fun bg(isAurora: Boolean): Int {
        val t = if (isAurora) THEME_AURORA else THEME_UILILY
        return bg(t)
    }
    fun bg(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_BG; THEME_MODERN_DARK -> MODERN_DARK_BG; THEME_MODERN_LIGHT -> MODERN_LIGHT_BG; else -> UILILY_BG
    })

    /** Card / surface color */
    fun surface(isAurora: Boolean): Int = surface(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun surface(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_SURFACE; THEME_MODERN_DARK -> MODERN_DARK_SURFACE; THEME_MODERN_LIGHT -> MODERN_LIGHT_SURFACE; else -> UILILY_SURFACE
    })

    /** Subtle second surface */
    fun surface2(isAurora: Boolean): Int = surface2(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun surface2(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_SURFACE; THEME_MODERN_DARK -> MODERN_DARK_SURFACE; THEME_MODERN_LIGHT -> MODERN_LIGHT_SURFACE2; else -> UILILY_SURFACE2
    })

    /** Primary brand color */
    fun primary(isAurora: Boolean): Int = primary(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun primary(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_PRIMARY; THEME_MODERN_DARK -> MODERN_DARK_PRIMARY; THEME_MODERN_LIGHT -> MODERN_LIGHT_PRIMARY; else -> UILILY_PRIMARY
    })

    /** Soft / secondary brand color */
    fun primaryLight(isAurora: Boolean): Int = primaryLight(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun primaryLight(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_PRIMARY_LIGHT; THEME_MODERN_DARK -> MODERN_DARK_PRIMARY_LIGHT; THEME_MODERN_LIGHT -> MODERN_LIGHT_PRIMARY_DARK; else -> UILILY_PRIMARY
    })

    /** Primary text color */
    fun textPrimary(isAurora: Boolean): Int = textPrimary(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun textPrimary(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_TEXT_PRIMARY; THEME_MODERN_DARK -> MODERN_DARK_TEXT_PRIMARY; THEME_MODERN_LIGHT -> MODERN_LIGHT_TEXT_PRIMARY; else -> UILILY_TEXT_PRIMARY
    })

    /** Secondary / muted text */
    fun textSecondary(isAurora: Boolean): Int = textSecondary(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun textSecondary(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_TEXT_SECONDARY; THEME_MODERN_DARK -> MODERN_DARK_TEXT_SECONDARY; THEME_MODERN_LIGHT -> MODERN_LIGHT_TEXT_SECONDARY; else -> UILILY_TEXT_SECONDARY
    })

    /** Hint text */
    fun textHint(isAurora: Boolean): Int = textHint(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun textHint(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_TEXT_SECONDARY; THEME_MODERN_DARK -> MODERN_DARK_TEXT_HINT; THEME_MODERN_LIGHT -> MODERN_LIGHT_TEXT_HINT; else -> UILILY_TEXT_HINT
    })

    /** Divider / separator color */
    fun divider(isAurora: Boolean): Int = divider(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun divider(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> "#1E1B2E"; THEME_MODERN_DARK -> MODERN_DARK_DIVIDER; THEME_MODERN_LIGHT -> MODERN_LIGHT_DIVIDER; else -> UILILY_DIVIDER
    })

    /** Avatar circle background */
    fun avatarBg(isAurora: Boolean): Int = avatarBg(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun avatarBg(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_PRIMARY_MID; THEME_MODERN_DARK -> MODERN_DARK_PRIMARY_MID; THEME_MODERN_LIGHT -> MODERN_LIGHT_PRIMARY_DARK; else -> UILILY_PRIMARY_DARK
    })

    /** Toolbar background */
    fun toolbarBg(isAurora: Boolean): Int = toolbarBg(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun toolbarBg(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_SURFACE; THEME_MODERN_DARK -> MODERN_DARK_TOOLBAR; THEME_MODERN_LIGHT -> MODERN_LIGHT_TOOLBAR; else -> UILILY_TOOLBAR
    })

    /** Toolbar title/icon color */
    fun toolbarText(isAurora: Boolean): Int = toolbarText(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun toolbarText(theme: Int) = if (theme == THEME_UILILY || theme == THEME_AURORA || theme == THEME_MODERN_DARK) Color.WHITE else Color.parseColor(MODERN_LIGHT_TEXT_PRIMARY)

    /** Tab indicator / active tab color */
    fun tabIndicator(isAurora: Boolean): Int = tabIndicator(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun tabIndicator(theme: Int) = Color.parseColor(when(theme) {
        THEME_AURORA -> AURORA_PRIMARY_LIGHT; THEME_MODERN_DARK -> MODERN_DARK_PRIMARY; THEME_MODERN_LIGHT -> MODERN_LIGHT_PRIMARY; else -> "#FFFFFF"
    })

    /** FAB / accent tint */
    fun accent(isAurora: Boolean): Int = accent(if (isAurora) THEME_AURORA else THEME_UILILY)
    fun accent(theme: Int) = primary(theme)

    /** Applies the ActionBar background consistent with the active theme. */
    fun applyActionBar(actionBar: ActionBar?, isAurora: Boolean) {
        applyActionBar(actionBar, if (isAurora) THEME_AURORA else THEME_UILILY)
    }
    fun applyActionBar(actionBar: ActionBar?, theme: Int) {
        actionBar?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(toolbarBg(theme)))
    }

    /** Sets the status bar color consistent with the theme background. */
    fun applyStatusBar(window: android.view.Window, isAurora: Boolean) {
        applyStatusBar(window, if (isAurora) THEME_AURORA else THEME_UILILY)
    }
    fun applyStatusBar(window: android.view.Window, theme: Int) {
        window.statusBarColor = toolbarBg(theme)
        val isLightContext = theme == THEME_MODERN_LIGHT
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            val flags = window.decorView.systemUiVisibility
            window.decorView.systemUiVisibility = if (isLightContext) {
                flags or android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            } else {
                flags and android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
        }
    }

    /** Styles an avatar TextView circle for the active theme. */
    fun applyAvatar(tv: TextView, isAurora: Boolean) {
        applyAvatar(tv, if (isAurora) THEME_AURORA else THEME_UILILY)
    }
    fun applyAvatar(tv: TextView, theme: Int) {
        val bg = tv.background as? GradientDrawable
        bg?.setColor(avatarBg(theme))
    }

    /** Styles an EditText search field for the active theme. */
    fun applySearchField(et: EditText, isAurora: Boolean) {
        applySearchField(et, if (isAurora) THEME_AURORA else THEME_UILILY)
    }
    fun applySearchField(et: EditText, theme: Int) {
        et.setTextColor(textPrimary(theme))
        et.setHintTextColor(textHint(theme))
        et.setBackgroundColor(surface2(theme))
    }

    /** ColorStateList shortcut for tinting */
    fun tint(color: Int): ColorStateList = ColorStateList.valueOf(color)

    fun formatDate(timestampMs: Long): String {
        return java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault()).format(java.util.Date(timestampMs))
    }

    fun formatTime(timestampMs: Long): String {
        return java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(timestampMs))
    }
}
