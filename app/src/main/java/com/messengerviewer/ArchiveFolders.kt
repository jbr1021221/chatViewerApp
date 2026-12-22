package com.messengerviewer

import android.content.Context
import android.net.Uri
import com.messengerviewer.instagram.instagramThreadKey

/** Archive-folder preferences shared by Settings and the inboxes. */
internal class ArchiveFolders(context: Context) {
    private val messenger = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val whatsapp = context.getSharedPreferences("wa_folders", Context.MODE_PRIVATE)

    var messengerTree: Uri?
        get() = messenger.getString("last_folder", null)?.let(Uri::parse)
        set(value) = messenger.edit().putString("last_folder", value?.toString()).apply()

    private val instagram = context.getSharedPreferences("instagram_archive_folders", Context.MODE_PRIVATE)

    var instagramTree: Uri?
        get() = instagram.getString("tree", null)?.let(Uri::parse)
        set(value) = instagram.edit().putString("tree", value?.toString()).apply()

    fun instagramMediaTree(thread: Uri): Uri? =
        instagram.getString("media:${instagramThreadKey(thread)}", null)?.let(Uri::parse)

    fun linkInstagramMedia(thread: Uri, tree: Uri) {
        instagram.edit().putString("media:${instagramThreadKey(thread)}", tree.toString()).apply()
    }

    val whatsappEntries: Set<String>
        get() = whatsapp.getStringSet("folder_entries", emptySet()).orEmpty()

    fun addWhatsApp(value: String, isTree: Boolean) {
        val entry = (if (isTree) "tree|" else "path|") + value
        whatsapp.edit().putStringSet("folder_entries", whatsappEntries + entry).apply()
    }

    fun clearWhatsApp() = whatsapp.edit().clear().apply()
}
