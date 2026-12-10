package com.messengerviewer

import android.content.Context
import androidx.annotation.StringRes
import com.messengerviewer.unified.ChatPlatform

internal enum class ChatStylePreference(
    @StringRes val label: Int,
    private val platform: ChatPlatform?
) {
    AUTO(R.string.chat_style_auto, null),
    WHATSAPP(R.string.chat_style_whatsapp, ChatPlatform.WHATSAPP),
    MESSENGER(R.string.chat_style_messenger, ChatPlatform.MESSENGER),
    INSTAGRAM(R.string.chat_style_instagram, ChatPlatform.INSTAGRAM);

    fun forSource(source: ChatPlatform): ChatPlatform = platform ?: source

    fun save(context: Context) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putString("chat_style", name)
            .apply()
    }

    companion object {
        fun read(context: Context): ChatStylePreference {
            val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getString("chat_style", null)
            return entries.firstOrNull { it.name == saved } ?: AUTO
        }
    }
}
