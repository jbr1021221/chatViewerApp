package com.messengerviewer.unified

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

object PersonProfileStore {
    internal const val PREF_NAME = "unified_persons"
    private const val V1 = "profiles_v1"
    private const val V2 = "profiles_v2"
    private val gson = Gson()
    private val profileListType = object : TypeToken<List<PersonProfile>>() {}.type

    @Synchronized
    fun getAll(context: Context): List<PersonProfile> = readOrMigrate(prefs(context)).orEmpty()

    @Synchronized
    fun save(context: Context, profile: PersonProfile): Boolean {
        require(!profile.sources.isNullOrEmpty())
        val prefs = prefs(context)
        val all = readOrMigrate(prefs)?.toMutableList() ?: return false
        val index = all.indexOfFirst { it.id == profile.id }
        val updated = profile.withSourceProjection()
        if (index >= 0) all[index] = updated else all.add(updated)
        return prefs.edit().putString(V2, gson.toJson(all)).commit()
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
        val migrated = legacy.map { it.withMigratedSources() }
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

    private fun PersonProfile.withMigratedSources(): PersonProfile = copy(sources = buildList {
        // Match the former timeline ordering when two platform timestamps are equal.
        whatsappFileUri?.takeIf { it.isNotBlank() }?.let {
            add(UnifiedSource("$id:WHATSAPP", ChatPlatform.WHATSAPP, it, "WhatsApp 1",
                whatsappFolderUri, whatsappMediaFolderUri))
        }
        messengerFileUri?.takeIf { it.isNotBlank() }?.let {
            add(UnifiedSource("$id:MESSENGER", ChatPlatform.MESSENGER, it, "Messenger 1",
                messengerFolderUri, messengerMediaFolderUri))
        }
    })
}
