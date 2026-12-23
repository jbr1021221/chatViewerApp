package com.messengerviewer.instagram

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.core.widget.NestedScrollView
import kotlin.math.abs

/** Let a caption consume vertical gestures until it reaches the edge in that direction. */
class ReelPageScrollView(context: Context, attrs: AttributeSet?) : NestedScrollView(context, attrs) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y
                parent.requestDisallowInterceptTouchEvent(canScrollVertically(-1) || canScrollVertically(1))
            }
            MotionEvent.ACTION_MOVE -> {
                val delta = event.y - downY
                if (abs(delta) > slop) {
                    parent.requestDisallowInterceptTouchEvent(canScrollVertically(if (delta > 0) -1 else 1))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                parent.requestDisallowInterceptTouchEvent(false)
        }
        return super.dispatchTouchEvent(event)
    }
}
