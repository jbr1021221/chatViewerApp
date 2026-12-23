package com.messengerviewer.imports

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.messengerviewer.unified.PersonProfileStore
import java.io.File

/**
 * Archives copied into the app's private storage. Each import lives in imports/<id>/<name>, with
 * its details in imports/<id>/import.properties. The copy is served by [ImportedArchivesProvider],
 * so the readers open it through the same document links as a folder chosen in place.
 */
internal object ImportedArchives {
    const val DIR = "imports"
    private const val STAGING = ".staging-"
    private const val INFO = "import.properties"

    data class Info(val id: String, val name: String, val source: String, val bytes: Long, val files: Int,
                    val created: Long, val isFile: Boolean,
                    /** Names and sizes of the ZIP parts it came from, so the same ZIP is not unpacked twice. */
                    val origin: String = "",
                    /** Not stored: true when an earlier import was reused instead of unpacking again. */
                    val reused: Boolean = false)

    fun root(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }
    fun authority(context: Context) = "${context.packageName}.imports"

    fun list(context: Context): List<Info> = root(context).listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(STAGING) }
        .mapNotNull { readInfo(it) }
        .sortedByDescending { it.created }

    /** Removes copies left by an import that was cancelled or interrupted. */
    fun clearStaging(context: Context) {
        root(context).listFiles().orEmpty().filter { it.name.startsWith(STAGING) }.forEach { it.deleteRecursively() }
    }

    fun stagingDir(context: Context, id: String) = File(root(context), STAGING + id)

    fun commit(context: Context, staging: File, info: Info): Boolean {
        File(staging, INFO).writer().use { out ->
            java.util.Properties().apply {
                setProperty("name", info.name)
                setProperty("source", info.source)
                setProperty("bytes", info.bytes.toString())
                setProperty("files", info.files.toString())
                setProperty("created", info.created.toString())
                setProperty("isFile", info.isFile.toString())
                setProperty("origin", info.origin)
            }.store(out, null)
        }
        return staging.renameTo(File(root(context), info.id))
    }

    private fun readInfo(dir: File): Info? = runCatching {
        val p = java.util.Properties().apply { File(dir, INFO).reader().use { load(it) } }
        Info(dir.name, p.getProperty("name"), p.getProperty("source").orEmpty(),
            p.getProperty("bytes").toLong(), p.getProperty("files").toInt(),
            p.getProperty("created").toLong(), p.getProperty("isFile").toBoolean(),
            p.getProperty("origin").orEmpty())
    }.getOrNull()

    /** The link the readers use: a folder tree, or a single document for one imported file. */
    fun uriFor(context: Context, info: Info): Uri {
        val docId = "${info.id}/${info.name}"
        return if (info.isFile) DocumentsContract.buildDocumentUri(authority(context), docId)
            else DocumentsContract.buildTreeDocumentUri(authority(context), docId)
    }

    /** Relative paths of every file in an import, below its top folder. */
    fun files(context: Context, info: Info): List<String> {
        val base = File(File(root(context), info.id), info.name)
        return base.walkTopDown().filter { it.isFile }.map { it.relativeTo(base).invariantSeparatorsPath }.toList()
    }

    /** A folder tree inside an import ("" for its top folder). */
    fun folderUri(context: Context, info: Info, relative: String): Uri =
        DocumentsContract.buildTreeDocumentUri(authority(context),
            if (relative.isEmpty()) "${info.id}/${info.name}" else "${info.id}/${info.name}/$relative")

    /** One file inside an import. */
    fun documentUri(context: Context, info: Info, relative: String): Uri =
        DocumentsContract.buildDocumentUri(authority(context), "${info.id}/${info.name}/$relative")

    fun delete(context: Context, info: Info) {
        File(root(context), info.id).deleteRecursively()
    }

    private val referencePrefs = listOf(
        "app", "instagram_archive_folders", "wa_folders", "whatsapp_chat", PersonProfileStore.PREF_NAME
    )

    private fun pointsAt(context: Context, info: Info, value: String) =
        value.contains(authority(context)) && value.contains("/${info.id}%2F")

    /** Whether any saved folder, chat link or Unified profile still points at this import. */
    fun inUse(context: Context, info: Info): Boolean {
        fun matches(value: Any?): Boolean = when (value) {
            is String -> pointsAt(context, info, value)
            is Set<*> -> value.any(::matches)
            else -> false
        }
        return referencePrefs.any { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.values.any(::matches)
        }
    }

    /**
     * After deleting an import, clears the saved folders and chat media links that pointed at it,
     * so those screens ask for a folder again. Unified profiles keep the source, shown as missing.
     */
    fun forgetReferences(context: Context, info: Info) {
        referencePrefs.filter { it != PersonProfileStore.PREF_NAME }.forEach { name ->
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val edit = prefs.edit()
            prefs.all.forEach { (key, value) ->
                when (value) {
                    is String -> if (pointsAt(context, info, value)) edit.remove(key)
                    is Set<*> -> {
                        val kept = value.filterIsInstance<String>().filterNot { pointsAt(context, info, it) }.toSet()
                        if (kept.size != value.size) edit.putStringSet(key, kept)
                    }
                }
            }
            edit.apply()
        }
    }
}

/** Plain helpers kept free of Android types so they can be unit-tested. */
internal object ImportPaths {
    /** Resolves a document id under [root], refusing anything that would leave it. */
    fun resolve(root: File, docId: String): File? {
        if (docId.isEmpty() || docId.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        val file = File(root, docId)
        val base = root.canonicalPath + File.separator
        return file.takeIf { it.canonicalPath.startsWith(base) }
    }

    fun isChild(parentId: String, docId: String) = docId == parentId || docId.startsWith("$parentId/")

    /** A name safe for one path segment, unique among [taken]. */
    fun uniqueName(raw: String, taken: Set<String>): String {
        val clean = raw.replace('/', '_').replace('\u0000', '_').trim().ifEmpty { "Archive" }
            .let { if (it == "." || it == "..") "Archive" else it }
        if (clean !in taken) return clean
        val dot = clean.lastIndexOf('.').takeIf { it > 0 } ?: clean.length
        val stem = clean.substring(0, dot)
        val ext = clean.substring(dot)
        var n = 1
        while ("$stem ($n)$ext" in taken) n++
        return "$stem ($n)$ext"
    }
}
