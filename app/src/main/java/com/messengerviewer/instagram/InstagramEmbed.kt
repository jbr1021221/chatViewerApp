package com.messengerviewer.instagram

/** Turns a shared Instagram post or reel link into its public embed page. Stories have no embed. */
internal object InstagramEmbed {
    private val LINK = Regex("""^https?://(?:www\.|m\.)?instagram\.com/(?:[A-Za-z0-9._]+/)?(p|reel|reels|tv)/([A-Za-z0-9_-]+)""")

    fun embedUrl(link: String?): String? {
        val match = LINK.find(link?.trim() ?: return null) ?: return null
        val type = match.groupValues[1].let { if (it == "reels") "reel" else it }
        return "https://www.instagram.com/$type/${match.groupValues[2]}/embed/"
    }

    /** True for a photo or carousel post link (/p/), as opposed to a reel or video. */
    fun isPost(link: String?): Boolean = embedUrl(link)?.contains("/p/") == true

    /** Pages the player may load itself; anything else is opened outside it. */
    fun isAllowedHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return ALLOWED.any { h == it || h.endsWith(".$it") }
    }

    /** Instagram's sign-in and checkpoint pages, which embedded players are sent to when signed out. */
    fun isSignInPath(path: String): Boolean =
        path.startsWith("/accounts/") || path.startsWith("/challenge") || path.startsWith("/two_factor")

    // facebook.com and fbcdn.net are allowed for "Log in with Facebook".
    private val ALLOWED = listOf("instagram.com", "cdninstagram.com", "facebook.com", "fbcdn.net")
}
