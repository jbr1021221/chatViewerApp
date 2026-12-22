package com.messengerviewer

private const val EDIT_MARKER = "<This message was edited>"

internal fun whatsappSearchableText(text: String?): String? =
    if (text?.trimEnd()?.endsWith(EDIT_MARKER) == true) {
        text.trimEnd().removeSuffix(EDIT_MARKER).trimEnd()
    } else text

internal fun whatsappDisplayText(text: String?): String? =
    whatsappSearchableText(text)?.takeUnless { it.isBlank() } ?: text
