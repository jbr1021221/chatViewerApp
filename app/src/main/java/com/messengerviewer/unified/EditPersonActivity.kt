package com.messengerviewer.unified

class EditPersonActivity : PersonSourcesActivity() {
    companion object {
        const val EXTRA_PROFILE_ID = "extra_profile_id"
        const val EXTRA_RELINK_SOURCE = "relink_source"
        const val EXTRA_FORCE_RELOAD = "force_source_reload"
    }
}
