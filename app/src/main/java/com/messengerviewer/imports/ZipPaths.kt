package com.messengerviewer.imports

/** Plain rules for ZIP imports, free of Android types so they can be unit-tested. */
internal object ZipPaths {
    /** A safe relative path for an entry, or null for junk and anything that would leave the import. */
    fun safeEntryPath(raw: String): String? {
        val name = raw.replace('\\', '/').trimStart('/')
        if (name.startsWith("__MACOSX/")) return null
        val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." || it.contains('\u0000') }) return null
        if (parts.last() == ".DS_Store") return null
        return parts.joinToString("/")
    }

    /** The import name for a set of ZIP parts: the first file's name without .zip. */
    fun importName(fileName: String): String =
        fileName.substringBeforeLast('.', fileName).takeIf { fileName.endsWith(".zip", ignoreCase = true) }
            ?: fileName

    /**
     * The folder (relative path, "" for the top) that directly holds the most matching files,
     * preferring the shallowest on a tie. Null when nothing matches.
     */
    fun bestFolder(files: List<String>, matches: (String) -> Boolean): String? =
        files.filter { matches(it.substringAfterLast('/')) }
            .groupingBy { it.substringBeforeLast('/', "") }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }
                .thenBy { if (it.key.isEmpty()) 0 else it.key.count { c -> c == '/' } + 1 }
                .thenBy { it.key })
            .firstOrNull()?.key

    /** A readable name for a conversation folder: its section and folder, e.g. "inbox / name_123". */
    fun threadLabel(folder: String): String {
        val parts = folder.split('/').filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "(top folder)"
            parts.size == 1 -> parts.single()
            else -> parts.takeLast(2).joinToString(" / ")
        }
    }

    fun matchingFiles(files: List<String>, matches: (String) -> Boolean): List<String> =
        files.filter { matches(it.substringAfterLast('/')) }.sorted()
}
