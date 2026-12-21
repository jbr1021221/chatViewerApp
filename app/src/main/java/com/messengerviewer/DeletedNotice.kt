package com.messengerviewer

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import kotlin.math.roundToInt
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

internal fun isUnsentNotice(text: CharSequence?, sender: String): Boolean {
    if (text == null || text.length > sender.length + 80) return false
    if (isWhatsAppDeletion(text)) return true
    val label = text.toString().trim().removeSuffix(".")
    return label.equals("Message unsent", true) ||
        label.equals("This message was unsent", true) ||
        label.equals("You unsent a message", true) ||
        label.equals("$sender unsent a message", true)
}

internal fun TextView.appendInlineTime(timestamp: TextView, deleted: Boolean) {
    if (timestamp.text.isEmpty()) return
    text = SpannableStringBuilder(text).apply {
        val start = length
        val time = SpannableStringBuilder(timestamp.text)
        for (index in time.indices) if (time[index] == ' ') time.replace(index, index + 1, "\u00a0")
        append("  ").append(time)
        setSpan(AbsoluteSizeSpan(timestamp.textSize.roundToInt()), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(if (deleted) currentTextColor else timestamp.currentTextColor), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
