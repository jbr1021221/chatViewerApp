package com.messengerviewer

import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.icu.text.BreakIterator
import java.util.Locale

/** Emoji size follows visible graphemes, including flags, skin tones and joined sequences. */
internal fun isStandaloneWhatsAppEmoji(value: CharSequence?): Boolean {
    if (value == null || value.length > 96) return false
    val text = value.toString().trim()
    if (text.isEmpty() || !UCharacter.hasBinaryProperty(text.codePointAt(0), UProperty.EMOJI)) return false
    val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(text)
    var start = iterator.first()
    var count = 0
    while (true) {
        val end = iterator.next()
        if (end == BreakIterator.DONE) return count in 1..3
        val glyph = text.substring(start, end)
        start = end
        if (glyph.all(Char::isWhitespace)) continue
        val first = glyph.codePointAt(0)
        val emoji = if (first in 0x30..0x39 || first == 0x23 || first == 0x2A) {
            '\u20E3' in glyph
        } else {
            UCharacter.hasBinaryProperty(first, UProperty.EMOJI_PRESENTATION) || first == 0x2764 ||
                ('\uFE0F' in glyph && UCharacter.hasBinaryProperty(first, UProperty.EMOJI))
        }
        if (!emoji || ++count > 3) return false
    }
}
