package com.messengerviewer.instagram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramEmbedTest {
    @Test fun reelLinks() {
        assertEquals("https://www.instagram.com/reel/Abc_1-x/embed/",
            InstagramEmbed.embedUrl("https://www.instagram.com/reel/Abc_1-x/?igsh=xyz"))
        assertEquals("https://www.instagram.com/reel/Abc/embed/", InstagramEmbed.embedUrl("https://instagram.com/reels/Abc/"))
        assertEquals("https://www.instagram.com/reel/Abc/embed/", InstagramEmbed.embedUrl("https://www.instagram.com/someone/reel/Abc/"))
    }

    @Test fun postsAndVideos() {
        assertEquals("https://www.instagram.com/p/Abc/embed/", InstagramEmbed.embedUrl("http://m.instagram.com/p/Abc"))
        assertEquals("https://www.instagram.com/tv/Abc/embed/", InstagramEmbed.embedUrl("https://www.instagram.com/tv/Abc/"))
    }

    @Test fun noEmbed() {
        assertNull(InstagramEmbed.embedUrl("https://www.instagram.com/stories/someone/123/"))
        assertNull(InstagramEmbed.embedUrl("https://www.instagram.com/someone/"))
        assertNull(InstagramEmbed.embedUrl("https://example.com/reel/Abc/"))
        assertNull(InstagramEmbed.embedUrl(null))
    }

    @Test fun hosts() {
        assertTrue(InstagramEmbed.isAllowedHost("www.instagram.com"))
        assertTrue(InstagramEmbed.isAllowedHost("scontent-x.cdninstagram.com"))
        assertFalse(InstagramEmbed.isAllowedHost("evilinstagram.com"))
        assertFalse(InstagramEmbed.isAllowedHost("example.com"))
        assertFalse(InstagramEmbed.isAllowedHost(null))
        assertTrue(InstagramEmbed.isAllowedHost("m.facebook.com"))
    }

    @Test fun postOrReel() {
        assertTrue(InstagramEmbed.isPost("https://www.instagram.com/p/Abc/"))
        assertFalse(InstagramEmbed.isPost("https://www.instagram.com/reel/Abc/"))
        assertFalse(InstagramEmbed.isPost(null))
    }

    @Test fun signInPages() {
        assertTrue(InstagramEmbed.isSignInPath("/accounts/login/"))
        assertTrue(InstagramEmbed.isSignInPath("/challenge/123/"))
        assertFalse(InstagramEmbed.isSignInPath("/reel/Abc/embed/"))
        assertFalse(InstagramEmbed.isSignInPath("/"))
    }
}
