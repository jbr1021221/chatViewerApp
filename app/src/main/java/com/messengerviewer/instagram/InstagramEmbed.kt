package com.messengerviewer.instagram

/** Turns a shared Instagram post or reel link into its public embed page. Stories have no embed. */
internal object InstagramEmbed {
    private val LINK = Regex("""^https?://(?:www\.|m\.)?instagram\.com/(?:[A-Za-z0-9._]+/)?(p|reel|reels|tv)/([A-Za-z0-9_-]+)""")

    fun embedUrl(link: String?): String? {
        val match = LINK.find(link?.trim() ?: return null) ?: return null
        val type = match.groupValues[1].let { if (it == "reels") "reel" else it }
        return "https://www.instagram.com/$type/${match.groupValues[2]}/embed/"
    }

    /** Pages the player may load itself; anything else is opened outside it. */
    fun isAllowedHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return ALLOWED.any { h == it || h.endsWith(".$it") }
    }

    private val ALLOWED = listOf("instagram.com", "cdninstagram.com")
}
