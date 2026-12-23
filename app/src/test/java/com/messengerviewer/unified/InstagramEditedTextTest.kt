package com.messengerviewer.unified

import com.messengerviewer.instagramDisplayText
import com.messengerviewer.isInstagramEdited
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramEditedTextTest {
    @Test fun trailingEditedMarkIsRemoved() {
        assertTrue(isInstagramEdited("see you there (edited)"))
        assertEquals("see you there", instagramDisplayText("see you there (edited)"))
        assertEquals("01234 56789", instagramDisplayText("01234 56789 (edited)  "))
    }

    @Test fun otherTextIsLeftAlone() {
        assertFalse(isInstagramEdited("I edited the photo"))
        assertFalse(isInstagramEdited("Edited it later"))
        assertFalse(isInstagramEdited("(edited)"))
        assertFalse(isInstagramEdited(null))
        assertEquals("I edited the photo", instagramDisplayText("I edited the photo"))
        assertEquals("(edited)", instagramDisplayText("(edited)"))
    }
}
