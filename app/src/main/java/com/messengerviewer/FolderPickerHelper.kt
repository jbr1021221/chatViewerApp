package com.messengerviewer

import android.content.Context
import android.content.Intent

object FolderPickerHelper {
    fun canUseDocumentTree(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        return intent.resolveActivity(context.packageManager) != null
    }
}
