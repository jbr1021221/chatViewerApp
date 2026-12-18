package com.messengerviewer

import android.content.Context
import android.net.Uri

/** The existing Messenger tree and WhatsApp tree/path entries shared by Settings and the inboxes. */
internal class ArchiveFolders(context: Context) {
    private val messenger = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val whatsapp = context.getSharedPreferences("wa_folders", Context.MODE_PRIVATE)

    var messengerTree: Uri?
        get() = messenger.getString("last_folder", null)?.let(Uri::parse)
        set(value) = messenger.edit().putString("last_folder", value?.toString()).apply()

    val whatsappEntries: Set<String>
        get() = whatsapp.getStringSet("folder_entries", emptySet()).orEmpty()

    fun addWhatsApp(value: String, isTree: Boolean) {
        val entry = (if (isTree) "tree|" else "path|") + value
        whatsapp.edit().putStringSet("folder_entries", whatsappEntries + entry).apply()
    }

    fun clearWhatsApp() = whatsapp.edit().clear().apply()
}
