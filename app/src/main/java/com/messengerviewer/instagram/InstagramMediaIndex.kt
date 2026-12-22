package com.messengerviewer.instagram

/** Keys are ordinary document names joined by slashes, relative to one granted folder. */
internal class InstagramMediaIndex<T : Any>(private val filesByPath: Map<String, T>) {
    private val uniqueBasenames = filesByPath.entries
        .groupBy { it.key.substringAfterLast('/') }
        .mapValues { (_, files) -> files.singleOrNull()?.value }

    fun resolve(reference: String): T? {
        val path = normalize(reference) ?: return null
        val repaired = repairInstagramText(path)
        filesByPath[path]?.let { return it }
        filesByPath[repaired]?.let { return it }
        val alternatives = sequenceOf(path, repaired).distinct()
        for (candidate in alternatives) {
            var suffix = candidate.substringAfter('/')
            while ('/' in suffix) {
                filesByPath[suffix]?.let { return it }
                suffix = suffix.substringAfter('/')
            }
        }
        return uniqueBasenames[path.substringAfterLast('/')] ?: uniqueBasenames[repaired.substringAfterLast('/')]
    }

    private fun normalize(reference: String): String? {
        val path = reference.trim().replace('\\', '/')
        if (path.startsWith('/') || ':' in path || '\u0000' in path) return null
        val parts = path.split('/')
        if (".." in parts) return null
        return parts.filter { it.isNotEmpty() && it != "." }.joinToString("/").ifEmpty { null }
    }
}
