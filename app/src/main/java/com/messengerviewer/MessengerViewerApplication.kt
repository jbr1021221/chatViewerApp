package com.messengerviewer

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

class MessengerViewerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(AppearancePreference.read(this).mode)
    }
}

internal enum class AppearancePreference(val label: Int, val mode: Int) {
    SYSTEM(R.string.theme_system, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    LIGHT(R.string.theme_light, AppCompatDelegate.MODE_NIGHT_NO),
    DARK(R.string.theme_dark, AppCompatDelegate.MODE_NIGHT_YES);

    fun apply(context: Context) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putString("appearance", name).apply()
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    companion object {
        fun read(context: Context): AppearancePreference {
            val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val saved = settings.getString("appearance", null)
            entries.firstOrNull { it.name == saved }?.let { return it }
            return when (settings.getInt("selected_theme", -1)) {
                ThemeHelper.THEME_AURORA, ThemeHelper.THEME_MODERN_DARK -> DARK
                ThemeHelper.THEME_UILILY, ThemeHelper.THEME_MODERN_LIGHT -> LIGHT
                else -> if (settings.getBoolean("use_modern_ui", false)) DARK else SYSTEM
            }
        }
    }
}
