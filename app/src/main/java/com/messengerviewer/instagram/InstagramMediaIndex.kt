package com.messengerviewer.instagram

/** Paths are relative to one granted folder. Preserve duplicate document names from providers. */
internal class InstagramMediaIndex<T : Any>(files: List<Pair<String, T>>) {
    constructor(files: Map<String, T>) : this(files.toList())

    private val byPath = files.groupBy({ it.first }, { it.second })
    private val byBasename = files.groupBy({ it.first.substringAfterLast('/') }, { it.second })

    fun resolve(reference: String, relink: (() -> T?)? = null): T? {
        val path = normalize(reference) ?: return null
        val name = path.substringAfterLast('/')
        val parent = path.substringBeforeLast('/', "").substringAfterLast('/')
        val names = setOf(name, repairInstagramText(name))

        if (parent == "photos" || parent == "videos" || parent == "audio") {
            val exact = names.flatMap { byPath["$parent/$it"].orEmpty() }
            if (exact.isNotEmpty()) return exact.singleOrNull()
        }

        val fallback = names.flatMap { byBasename[it].orEmpty() }
        if (fallback.isNotEmpty()) return fallback.singleOrNull()
        return relink?.invoke()
    }

    private fun normalize(reference: String): String? {
        val path = reference.trim().replace('\\', '/')
        if (path.startsWith('/') || ':' in path || '\u0000' in path) return null
        val parts = path.split('/')
        if (".." in parts) return null
        return parts.filter { it.isNotEmpty() && it != "." }.joinToString("/").ifEmpty { null }
    }
}
