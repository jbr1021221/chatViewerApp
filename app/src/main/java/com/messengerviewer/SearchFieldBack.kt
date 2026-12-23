package com.messengerviewer

import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Decides when Back belongs to a search field. Back is claimed only while the field has focus,
 * and the keyboard closing while the field is focused (which the system may do on its own first
 * Back) also asks for the focus to go.
 */
internal class SearchBackState {
    var fieldFocused = false
        private set
    private var keyboardVisible = false

    /** Whether the next Back should only remove focus from the field. */
    val interceptsBack get() = fieldFocused

    fun onFocusChanged(focused: Boolean) { fieldFocused = focused }

    /** Returns true when the keyboard has just closed while the field still had focus. */
    fun onKeyboardChanged(visible: Boolean): Boolean {
        val closed = keyboardVisible && !visible
        keyboardVisible = visible
        return closed && fieldFocused
    }

    /** Back was handled: the field gives up focus. */
    fun onBackHandled() { fieldFocused = false }
}

/**
 * While [field] has focus, Back hides the keyboard and clears focus without leaving the screen.
 * The query and any results stay as they are. Focus moves to the activity's content frame so it
 * does not jump straight back to the field in touch mode.
 */
internal class SearchFieldBack private constructor(
    private val activity: ComponentActivity,
    private val field: EditText
) {
    private val state = SearchBackState()
    private val sink: ViewGroup = activity.findViewById(android.R.id.content)
    private val callback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { release() }
    }
    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> sync() }
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        val visible = ViewCompat.getRootWindowInsets(field)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (state.onKeyboardChanged(visible)) release()
    }

    init {
        sink.isFocusableInTouchMode = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) sink.defaultFocusHighlightEnabled = false
        field.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = attach()
            override fun onViewDetachedFromWindow(v: View) = detach()
        })
        if (field.isAttachedToWindow) attach()
    }

    private fun attach() {
        field.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
        field.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        // Added last, so it runs before callbacks registered earlier (such as the ViewPager one).
        callback.remove()
        activity.onBackPressedDispatcher.addCallback(callback)
        sync()
    }

    private fun detach() {
        field.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        field.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        callback.remove()
        state.onFocusChanged(false)
        callback.isEnabled = false
    }

    private fun sync() {
        state.onFocusChanged(field.hasFocus())
        callback.isEnabled = state.interceptsBack
    }

    /** For screens that still override onBackPressed: returns true when Back was used here. */
    fun handleBack(): Boolean {
        sync()
        if (!state.interceptsBack) return false
        release()
        return true
    }

    private fun release() {
        WindowCompat.getInsetsController(activity.window, field).hide(WindowInsetsCompat.Type.ime())
        if (field.hasFocus() && !sink.requestFocus()) field.clearFocus()
        state.onBackHandled()
        callback.isEnabled = false
    }

    companion object {
        private val key = R.id.searchFieldBack

        /** Installs once per field; later calls return the same handler. */
        fun install(activity: ComponentActivity, field: EditText): SearchFieldBack =
            field.getTag(key) as? SearchFieldBack
                ?: SearchFieldBack(activity, field).also { field.setTag(key, it) }
    }
}
