package com.messengerviewer

private const val EDIT_MARKER = "<This message was edited>"

internal fun whatsappSearchableText(text: String?): String? =
    if (text?.trimEnd()?.endsWith(EDIT_MARKER) == true) {
        text.trimEnd().removeSuffix(EDIT_MARKER).trimEnd()
    } else text

internal fun whatsappDisplayText(text: String?): String? =
    whatsappSearchableText(text)?.takeUnless { it.isBlank() } ?: text

private const val INSTAGRAM_EDITED = "(edited)"

/** Instagram exports end an edited message with " (edited)". */
internal fun isInstagramEdited(text: String?): Boolean =
    text?.trimEnd()?.endsWith(INSTAGRAM_EDITED) == true &&
        text.trimEnd().removeSuffix(INSTAGRAM_EDITED).isNotBlank()

internal fun instagramDisplayText(text: String?): String? =
    if (isInstagramEdited(text)) text!!.trimEnd().removeSuffix(INSTAGRAM_EDITED).trimEnd() else text
