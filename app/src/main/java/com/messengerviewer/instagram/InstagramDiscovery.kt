package com.messengerviewer.instagram

internal enum class InstagramSection { INBOX, REQUESTS }
internal data class InstagramEntry<T>(val value: T, val name: String, val directory: Boolean)
internal data class InstagramThreadLocation<T>(
    val folder: InstagramEntry<T>,
    val section: InstagramSection,
    val parts: List<InstagramEntry<T>>
)
internal data class InstagramSelection<T>(val threads: List<InstagramThreadLocation<T>>, val canInferOwner: Boolean)

/** The provider lists immediate children without opening any files. */
internal fun <T> discoverInstagram(
    root: InstagramEntry<T>,
    children: (T) -> List<InstagramEntry<T>>
): InstagramSelection<T> {
    val rootEntries = children(root.value)
    fun parts(entries: List<InstagramEntry<T>>) =
        entries.filter { !it.directory && instagramPartNumber(it.name) != null }

    val direct = parts(rootEntries)
    if (direct.isNotEmpty()) {
        return InstagramSelection(listOf(InstagramThreadLocation(root, InstagramSection.INBOX, direct)), false)
    }

    fun conversations(entries: List<InstagramEntry<T>>, section: InstagramSection) =
        entries.filter { it.directory }.mapNotNull { folder ->
            val files = parts(children(folder.value))
            files.takeIf { it.isNotEmpty() }?.let { InstagramThreadLocation(folder, section, it) }
        }

    if (root.name == "inbox") {
        return InstagramSelection(conversations(rootEntries, InstagramSection.INBOX), true)
    }
    if (root.name == "message_requests") {
        return InstagramSelection(conversations(rootEntries, InstagramSection.REQUESTS), false)
    }

    val queue = ArrayDeque<Pair<InstagramEntry<T>, Int>>()
    val visited = mutableSetOf<T>()
    queue.add(root to 0)
    while (queue.isNotEmpty()) {
        val (entry, depth) = queue.removeFirst()
        if (!visited.add(entry.value)) continue
        val entries = if (depth == 0) rootEntries else children(entry.value)
        if (depth == 0 || entry.name == "messages") {
            val inbox = entries.firstOrNull { it.directory && it.name == "inbox" }
            if (inbox != null) {
                val requests = entries.firstOrNull { it.directory && it.name == "message_requests" }
                val threads = conversations(children(inbox.value), InstagramSection.INBOX) +
                    requests?.let { conversations(children(it.value), InstagramSection.REQUESTS) }.orEmpty()
                return InstagramSelection(threads, entry.name == "messages")
            }
        }
        if (depth < 4) entries.filter { it.directory }.forEach { queue.add(it to depth + 1) }
    }
    return InstagramSelection(emptyList(), false)
}

/** Require a unique recurring participant with strong coverage across distinct inbox chats. */
internal fun inferInstagramOwner(participantsByChat: List<List<String>>): String? {
    val chats = participantsByChat.map { names ->
        names.map(String::trim).filter(String::isNotEmpty).distinct()
    }.filter { it.size >= 2 }
    if (chats.size < 5) return null

    val ranked = chats.flatten().groupingBy { it }.eachCount().entries
        .filterNot { it.key.equals("Instagram User", ignoreCase = true) }
        .sortedByDescending { it.value }
    val winner = ranked.firstOrNull() ?: return null
    val runnerUp = ranked.getOrNull(1)?.value ?: 0
    val minimumCoverage = (chats.size.toLong() * 4 + 4) / 5
    val minimumLead = maxOf(2, (chats.size + 4) / 5)
    return winner.key.takeIf { winner.value >= minimumCoverage && winner.value - runnerUp >= minimumLead }
}

internal fun instagramDisplayTitle(title: String?, participants: List<String>, owner: String?, fallback: String): String {
    if (owner != null && participants.size == 2 && owner in participants) {
        return participants.first { it != owner }
    }
    return title ?: participants.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: fallback
}
