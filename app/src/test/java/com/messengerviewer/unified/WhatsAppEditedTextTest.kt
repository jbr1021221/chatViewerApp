package com.messengerviewer.unified

import com.messengerviewer.whatsappDisplayText
import com.messengerviewer.whatsappSearchableText
import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsAppEditedTextTest {
    private val marker = "<This message was edited>"

    @Test
    fun terminalMarkerIsRemovedFromTextIncludingEmoji() {
        assertEquals("Short", whatsappDisplayText("Short $marker"))
        assertEquals("First line\nSecond line", whatsappDisplayText("First line\nSecond line\n$marker "))
        assertEquals("😀", whatsappDisplayText("😀 $marker"))
    }

    @Test
    fun markerOnlyStaysVisibleAndIsExcludedFromSearch() {
        assertEquals(marker, whatsappDisplayText(marker))
        assertEquals("", whatsappSearchableText(marker))
    }

    @Test
    fun embeddedTextIsPreserved() {
        val text = "Quoted $marker in an example"
        assertEquals(text, whatsappDisplayText(text))
        assertEquals(text, whatsappSearchableText(text))
    }
}
