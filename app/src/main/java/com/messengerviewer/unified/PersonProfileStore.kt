package com.messengerviewer.unified

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.UUID

object PersonProfileStore {
    private const val PREF_NAME = "unified_persons"
    private const val V1 = "profiles_v1"
    private const val V2 = "profiles_v2"
    private val gson = Gson()
    private val profileListType = object : TypeToken<List<PersonProfile>>() {}.type

    @Synchronized
    fun getAll(context: Context): List<PersonProfile> = readOrMigrate(prefs(context)).orEmpty()

    @Synchronized
    fun save(context: Context, profile: PersonProfile) {
        val prefs = prefs(context)
        val all = readOrMigrate(prefs)?.toMutableList() ?: return
        val index = all.indexOfFirst { it.id == profile.id }
        // The current editor still writes the two fixed slots. Reconcile its edits by
        // updating only the first source in each slot, retaining stable IDs and any other sources.
        val updated = profile.withLegacySlots(all.getOrNull(index)?.sources.orEmpty())
        if (index >= 0) all[index] = updated else all.add(updated)
        prefs.edit().putString(V2, gson.toJson(all)).apply()
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        val prefs = prefs(context)
        val profiles = readOrMigrate(prefs) ?: return
        prefs.edit().putString(V2, gson.toJson(profiles.filterNot { it.id == id })).apply()
    }

    private fun readOrMigrate(prefs: SharedPreferences): List<PersonProfile>? {
        if (prefs.contains(V2)) return read(prefs, V2)?.map { it.withSourceProjection() }
        val legacy = if (prefs.contains(V1)) read(prefs, V1) ?: return null else emptyList()
        val migrated = legacy.map { it.withLegacySlots(emptyList(), migrating = true) }
        return if (prefs.edit().putString(V2, gson.toJson(migrated)).commit()) migrated else null
    }

    private fun read(prefs: SharedPreferences, key: String): List<PersonProfile>? = runCatching {
        val json = prefs.getString(key, null) ?: return null
        val profiles = gson.fromJson<List<PersonProfile>>(json, profileListType) ?: return null
        profiles.takeIf { list ->
            list.all { it.id.isNotBlank() && (key == V1 || it.sources != null) }
        }
    }.getOrNull()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun PersonProfile.withSourceProjection(): PersonProfile {
        val whatsapp = sources?.firstOrNull { it.platform == ChatPlatform.WHATSAPP }
        val messenger = sources?.firstOrNull { it.platform == ChatPlatform.MESSENGER }
        return copy(
            whatsappFileUri = whatsapp?.exportUri,
            whatsappFolderUri = if (whatsapp == null) whatsappFolderUri else whatsapp.chatFolderUri,
            whatsappMediaFolderUri = if (whatsapp == null) whatsappMediaFolderUri else whatsapp.mediaFolderUri,
            messengerFileUri = messenger?.exportUri,
            messengerFolderUri = if (messenger == null) messengerFolderUri else messenger.chatFolderUri,
            messengerMediaFolderUri = if (messenger == null) messengerMediaFolderUri else messenger.mediaFolderUri
        )
    }

    private fun PersonProfile.withLegacySlots(
        previousSources: List<UnifiedSource>,
        migrating: Boolean = false
    ): PersonProfile {
        val links = previousSources.toMutableList()

        fun update(platform: ChatPlatform, label: String, export: String?, folder: String?, media: String?) {
            val slotId = sources?.firstOrNull { it.platform == platform }?.id
            val index = if (slotId != null) links.indexOfFirst { it.id == slotId }
                else links.indexOfFirst { it.platform == platform }
            val previous = links.getOrNull(index)
            if (export.isNullOrBlank()) {
                if (index >= 0) links.removeAt(index)
                return
            }
            val source = previous?.copy(exportUri = export, chatFolderUri = folder, mediaFolderUri = media)
                ?: UnifiedSource(
                    id = if (migrating) "$id:${platform.name}" else UUID.randomUUID().toString(),
                    platform = platform,
                    exportUri = export,
                    label = label,
                    chatFolderUri = folder,
                    mediaFolderUri = media
                )
            if (index >= 0) links[index] = source else links.add(source)
        }

        // Preserve legacy ordering for WhatsApp and Messenger messages with the same timestamp.
        update(ChatPlatform.WHATSAPP, "WhatsApp 1", whatsappFileUri, whatsappFolderUri, whatsappMediaFolderUri)
        update(ChatPlatform.MESSENGER, "Messenger 1", messengerFileUri, messengerFolderUri, messengerMediaFolderUri)
        return copy(sources = links)
    }
}
