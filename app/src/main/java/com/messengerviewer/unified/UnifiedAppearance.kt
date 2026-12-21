package com.messengerviewer.unified

import com.messengerviewer.ChatStylePreference

/** A presentation choice from the full archive, independent of search and filter chips. */
internal fun ChatStylePreference.unifiedPlatform(
    sources: List<UnifiedSource>,
    messages: List<UnifiedMessage>
): ChatPlatform {
    if (this != ChatStylePreference.AUTO) return forSource(ChatPlatform.MESSENGER)
    val totals = messages.groupingBy { it.platform }.eachCount()
    val platforms = sources.map { it.platform }.distinct().ifEmpty { totals.keys.toList() }
    // Use source order when counts tie or the profile has not finished loading.
    return platforms.maxByOrNull { totals[it] ?: 0 } ?: ChatPlatform.MESSENGER
}
