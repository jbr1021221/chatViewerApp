package com.messengerviewer.instagram

import com.messengerviewer.buildMessengerTimeline
import com.messengerviewer.exactTimelinePosition
import com.messengerviewer.unified.ChatPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class InstagramSharedMediaTest {
    @Test fun countsAndSortsLargeArchiveUsingDeclaredMediaTypes() {
        val records = buildList {
            repeat(633) { index ->
                val host = if (index < 4) "facebook.com" else "instagram.com"
                add("""{"timestamp_ms":${index + 1},"share":{"link":"https://$host/reel/synthetic-$index"}}""")
            }
            repeat(14) { add("""{"share":{"link":"https://instagram.com/p/synthetic-$it"}}""") }
            add("""{"share":{"link":"https://instagram.com/stories/synthetic/1"}}""")
            add("""{"share":{"link":"https://giphy.com/gifs/synthetic"}}""")
            add("""{"share":{"link":"https://example.invalid/synthetic"}}""")
            repeat(12) { add("""{"photos":[{"uri":"photos/synthetic-$it.jpg"}]}""") }
            add("""{"videos":[{"uri":"videos/synthetic.mp4"}],"audio_files":[{"uri":"audio/synthetic.mp4"}]}""")
        }
        val media = InstagramSharedMedia(readArchive(records))
        assertEquals(listOf(633, 12, 1, 1), listOf(media.reels, media.images, media.videos, media.audio))
        assertEquals(648, media.count(null))
        assertEquals(14, media.count(InstagramShareKind.POST))
        assertEquals(1, media.count(InstagramShareKind.STORY))
        val oldest = media.pages(InstagramShareKind.REEL, newestFirst = false)
        val newest = media.pages(InstagramShareKind.REEL, newestFirst = true)
        assertSame(oldest.last(), newest.first())
        assertSame(oldest.first(), newest.last())
    }

    @Test fun jumpsToExactVisibleShareAfterHiddenNoticeAndTimestampTie() {
        val visible = readArchive(listOf(
            """{"sender_name":"Synthetic","timestamp_ms":1000,"content":"liked a message"}""",
            """{"timestamp_ms":2000,"content":"Synthetic neighboring message","reactions":[{"actor":"Synthetic","reaction":"❤"}]}""",
            """{"timestamp_ms":2000,"share":{"link":"https://instagram.com/reel/synthetic"}}"""
        ))
        assertEquals(2, visible.size)
        val share = InstagramSharedMedia(visible).shares.single()
        val rows = buildMessengerTimeline(visible, "", ChatPlatform.INSTAGRAM, "", emptySet())
        assertEquals(2, exactTimelinePosition(rows, share))
        assertEquals(-1, exactTimelinePosition(rows, share.copy()))
    }

    private fun readArchive(records: List<String>) = readInstagramConversation(listOf(
        InstagramArchivePart(1) { records.joinToString(",", """{"messages":[""", "]}").reader() }
    )).archive!!.messages
}
