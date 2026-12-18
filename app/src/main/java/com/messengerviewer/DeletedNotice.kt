package com.messengerviewer

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.widget.TextView

// Plain-text WhatsApp exports have no separate deletion flag. Match the entire notice only.
internal fun isWhatsAppDeletion(text: CharSequence?): Boolean {
    if (text == null || text.length > 80) return false
    val notice = text.trim { it.isWhitespace() || it == '\u200e' || it == '\u200f' || it == '\ufeff' }
        .removeSuffix(".").toString()
    return notice.equals("This message was deleted", ignoreCase = true) ||
        notice.equals("You deleted this message", ignoreCase = true) ||
        notice == "এই মেসেজটি ডিলিট করা হয়েছে" || notice == "আপনি এই মেসেজটি ডিলিট করেছেন"
}

internal fun TextView.showDeletedNotice() {
    // Keep the timestamp appended by the WhatsApp adapter outside the italic span.
    text = SpannableString(text).apply {
        setSpan(StyleSpan(Typeface.ITALIC), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    val icon = requireNotNull(context.getDrawable(R.drawable.ic_message_deleted)).mutate()
    icon.setTint(currentTextColor)
    compoundDrawablePadding = resources.getDimensionPixelSize(R.dimen.stitch_space_gutter_xs)
    setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
}
