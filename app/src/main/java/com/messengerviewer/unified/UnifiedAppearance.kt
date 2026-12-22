package com.messengerviewer.unified

import com.messengerviewer.ChatStylePreference

/** A presentation choice from the full archive, independent of search and filter chips. */
internal fun ChatStylePreference.unifiedPlatform(
    sources: List<UnifiedSource>,
    messages: List<UnifiedMessage>
): ChatPlatform {
    if (this != ChatStylePreference.AUTO) return forSource(ChatPlatform.MESSENGER)
    // The chat opens at the newest messages, so start from their platform. The header and
    // composer then follow whichever platform is on screen (see UnifiedChatFragment).
    // The merged timeline is ascending, with stable source order for identical timestamps.
    messages.lastOrNull()?.let { return it.platform }
    val platforms = sources.map { it.platform }.distinct()
    return platforms.lastOrNull() ?: ChatPlatform.MESSENGER
}
