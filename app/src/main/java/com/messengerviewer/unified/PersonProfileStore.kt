package com.messengerviewer.unified

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

object PersonProfileStore {
    private const val PREF_NAME = "unified_persons"
    private const val KEY = "profiles_v1"
    private val gson = Gson()

    fun getAll(context: Context): List<PersonProfile> {
        val json = prefs(context).getString(KEY, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<PersonProfile>>() {}.type
            gson.fromJson<List<PersonProfile>>(json, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    fun save(context: Context, profile: PersonProfile) {
        val all = getAll(context).toMutableList()
        val i = all.indexOfFirst { it.id == profile.id }
        if (i >= 0) all[i] = profile else all.add(profile)
        persist(context, all)
    }

    fun delete(context: Context, id: String) =
        persist(context, getAll(context).filter { it.id != id })

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun persist(ctx: Context, list: List<PersonProfile>) =
        prefs(ctx).edit().putString(KEY, gson.toJson(list)).apply()
}
