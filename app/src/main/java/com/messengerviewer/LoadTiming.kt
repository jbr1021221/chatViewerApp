package com.messengerviewer

import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.LiveData

// Measure the first loaded frame without logging file names or message content.
internal fun <T> ComponentActivity.measureFirstLoad(state: LiveData<T>, success: T) {
    if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
    val start = SystemClock.elapsedRealtime()
    var reported = false
    state.observe(this) {
        if (it == success && !reported) {
            reported = true
            window.decorView.doOnPreDraw {
                Log.i("ArchiveTiming", "${javaClass.simpleName} first success frame ${SystemClock.elapsedRealtime() - start} ms")
            }
        }
    }
}
