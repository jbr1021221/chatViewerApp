package com.messengerviewer

import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView

internal class ChatSearchResults(private val bar: View, private val list: RecyclerView) {
    private val count: TextView = bar.findViewById(R.id.searchMatchCount)
    private val previous: View = bar.findViewById(R.id.searchPreviousMatch)
    private val next: View = bar.findViewById(R.id.searchNextMatch)
    private var positions: List<Int> = emptyList()
    private var selected = 0

    init {
        previous.setOnClickListener { move(-1) }
        next.setOnClickListener { move(1) }
    }

    val selectedIndex: Int get() = selected

    fun show(query: String, matchingPositions: List<Int>, selectedIndex: Int = 0, scroll: Boolean = true) {
        positions = matchingPositions
        selected = selectedIndex.coerceIn(0, positions.lastIndex.coerceAtLeast(0))
        bar.isVisible = query.isNotBlank()
        render()
        if (scroll && bar.isVisible && positions.isNotEmpty()) list.scrollToPosition(positions[selected])
    }

    fun first() {
        if (positions.isEmpty()) return
        selected = 0
        list.scrollToPosition(positions.first())
        render()
    }

    private fun move(by: Int) {
        if (positions.isEmpty()) return
        selected = Math.floorMod(selected + by, positions.size)
        list.scrollToPosition(positions[selected])
        render()
    }

    private fun render() {
        count.text = if (positions.isEmpty()) bar.context.getString(R.string.search_no_matches)
        else bar.context.getString(R.string.search_match_position, selected + 1, positions.size)
        previous.isEnabled = positions.size > 1
        next.isEnabled = previous.isEnabled
    }
}

internal fun highlightChatMatches(view: TextView, query: String) {
    if (query.isBlank()) return
    val original = view.text
    val text = original.toString()
    var index = text.indexOf(query, ignoreCase = true)
    if (index < 0) return

    val highlight = ContextCompat.getColor(view.context, R.color.stitch_secondary_container)
    val foreground = ContextCompat.getColor(view.context, R.color.stitch_on_secondary_container)
    val result = SpannableString(original)
    while (index >= 0) {
        val end = index + query.length
        result.setSpan(BackgroundColorSpan(highlight), index, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        result.setSpan(ForegroundColorSpan(foreground), index, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        index = text.indexOf(query, startIndex = end, ignoreCase = true)
    }
    view.text = result
}
