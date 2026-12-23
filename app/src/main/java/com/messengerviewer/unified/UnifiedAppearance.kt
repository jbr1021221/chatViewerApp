package com.messengerviewer.unified

import com.messengerviewer.ChatStylePreference

/** A presentation choice from the full archive, independent of search and filter chips. */
internal fun ChatStylePreference.unifiedPlatform(
    sources: List<UnifiedSource>,
    messages: List<UnifiedMessage>
): ChatPlatform {
    if (this != ChatStylePreference.AUTO) return forSource(ChatPlatform.MESSENGER)
    // Auto gives the whole chat one look: the platform with the most messages, so it does not
    // change while scrolling. Ties go to the platform of the newest message.
    if (messages.isNotEmpty()) {
        val counts = messages.groupingBy { it.platform }.eachCount()
        val most = counts.values.max()
        val newest = messages.last().platform
        return if (counts[newest] == most) newest else counts.entries.first { it.value == most }.key
    }
    val platforms = sources.map { it.platform }.distinct()
    return platforms.lastOrNull() ?: ChatPlatform.MESSENGER
}
