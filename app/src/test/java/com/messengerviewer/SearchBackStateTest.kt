package com.messengerviewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchBackStateTest {
    @Test fun backIsNotClaimedWithoutFocus() {
        assertFalse(SearchBackState().interceptsBack)
    }

    @Test fun backIsClaimedWhileFocusedAndReleasedAfterHandling() {
        val state = SearchBackState()
        state.onFocusChanged(true)
        assertTrue(state.interceptsBack)
        state.onBackHandled()
        assertFalse(state.interceptsBack)
    }

    @Test fun losingFocusReleasesBack() {
        val state = SearchBackState()
        state.onFocusChanged(true)
        state.onFocusChanged(false)
        assertFalse(state.interceptsBack)
    }

    @Test fun keyboardClosingWhileFocusedAsksToClearFocus() {
        val state = SearchBackState()
        state.onFocusChanged(true)
        assertFalse(state.onKeyboardChanged(true))
        assertTrue(state.onKeyboardChanged(false))
    }

    @Test fun keyboardOpeningOrStayingHiddenDoesNothing() {
        val state = SearchBackState()
        state.onFocusChanged(true)
        assertFalse(state.onKeyboardChanged(false))
        assertFalse(state.onKeyboardChanged(true))
        assertFalse(state.onKeyboardChanged(true))
    }

    @Test fun keyboardClosingForAnotherFieldIsIgnored() {
        val state = SearchBackState()
        state.onKeyboardChanged(true)
        assertFalse(state.onKeyboardChanged(false))
        assertFalse(state.interceptsBack)
    }
}
