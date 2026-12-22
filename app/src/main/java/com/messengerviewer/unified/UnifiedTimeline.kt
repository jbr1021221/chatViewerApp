package com.messengerviewer.unified

import com.messengerviewer.whatsappSearchableText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.PriorityQueue

internal sealed interface UnifiedFilter {
    data object All : UnifiedFilter
    data class Platform(val platform: ChatPlatform) : UnifiedFilter
    data class Source(val id: String) : UnifiedFilter

    fun accepts(message: UnifiedMessage): Boolean = when (this) {
        All -> true
        is Platform -> message.platform == platform
        is Source -> message.sourceId == id
    }
}

internal data class UnifiedTimeline(
    val items: List<UnifiedChatItem> = emptyList(),
    val query: String = "",
    val filter: UnifiedFilter = UnifiedFilter.All,
    val aliases: Map<String, String> = emptyMap()
)

internal fun mergeUnifiedSources(sources: List<List<UnifiedMessage>>): List<UnifiedMessage> {
    data class Head(val source: Int, val iterator: Iterator<UnifiedMessage>, val message: UnifiedMessage)
    val queue = PriorityQueue(compareBy<Head> { it.message.timestamp }.thenBy { it.source })
    sources.forEachIndexed { index, rows ->
        val iterator = rows.iterator()
        if (iterator.hasNext()) queue.add(Head(index, iterator, iterator.next()))
    }
    return buildList(sources.sumOf { it.size }) {
        while (queue.isNotEmpty()) {
            val head = queue.remove()
            add(head.message)
            if (head.iterator.hasNext()) queue.add(head.copy(message = head.iterator.next()))
        }
    }
}

private data class DuplicateKey(val platform: ChatPlatform, val timestamp: Long, val sender: String, val text: String)

internal fun buildUnifiedTimeline(
    messages: List<UnifiedMessage>,
    sources: List<UnifiedSource>,
    removeDuplicates: Boolean,
    query: String,
    filter: UnifiedFilter,
    checkActive: () -> Unit = {}
): UnifiedTimeline {
    val aliases = mutableMapOf<String, String>()
    val items = mutableListOf<UnifiedChatItem>()
    val sourceLabels = sources.associate { it.id to it.label }
    var lastDate = ""
    var lastSource: String? = null
    var duplicateTimestamp: Long? = null
    val canonical = mutableMapOf<DuplicateKey, MutableList<String>>()
    val occurrences = mutableMapOf<Pair<String, DuplicateKey>, Int>()
    val date = SimpleDateFormat("MMMM d, yyyy", Locale.getDefault())

    for (message in messages) {
        checkActive()
        val text = message.textContent
        // Identical timestamps are inside both sources' date ranges. Keep one original
        // per occurrence within a source, pairing that occurrence across other sources.
        if (removeDuplicates && sources.size > 1 && message.timestamp > 0 && !text.isNullOrEmpty() &&
            !message.isUnsent) {
            if (duplicateTimestamp != message.timestamp) {
                canonical.clear()
                occurrences.clear()
                duplicateTimestamp = message.timestamp
            }
            val key = DuplicateKey(message.platform, message.timestamp, message.senderName, text)
            val occurrenceKey = message.sourceId to key
            val position = occurrences[occurrenceKey] ?: 0
            occurrences[occurrenceKey] = position + 1
            val originals = canonical.getOrPut(key) { mutableListOf() }
            val original = originals.getOrNull(position)
            if (original != null) {
                aliases[message.id] = original
                continue
            }
            originals.add(message.id)
        }
        if (!filter.accepts(message)) continue
        if (query.isNotEmpty()) {
            val searchable = if (message.platform == ChatPlatform.WHATSAPP) whatsappSearchableText(text) else text
            if (searchable?.contains(query, ignoreCase = true) != true) continue
        }
        val day = date.format(Date(message.timestamp))
        if (day != lastDate) {
            items.add(UnifiedChatItem.DateHeader(day))
            lastDate = day
        }
        if (lastSource != null && message.sourceId != lastSource) {
            val label = sourceLabels[message.sourceId] ?: message.platform.sourceName
            items.add(UnifiedChatItem.SourceDivider("Switched to $label", message.id))
        }
        lastSource = message.sourceId
        items.add(UnifiedChatItem.MessageItem(message))
    }
    return UnifiedTimeline(items, query, filter, aliases)
}

internal fun legacyUnifiedStars(rows: List<UnifiedMessage>, timestamps: Set<Long>): Set<String> {
    if (timestamps.isEmpty()) return emptySet()
    val sourceAtTimestamp = mutableMapOf<Long, String>()
    val ambiguous = mutableSetOf<Long>()
    for (row in rows) if (row.platform != ChatPlatform.INSTAGRAM && row.timestamp in timestamps) {
        val previous = sourceAtTimestamp.putIfAbsent(row.timestamp, row.sourceId)
        if (previous != null && previous != row.sourceId) ambiguous.add(row.timestamp)
    }
    return rows.asSequence().filter {
        it.platform == ChatPlatform.MESSENGER && it.timestamp in timestamps && it.timestamp !in ambiguous
    }.mapTo(mutableSetOf()) { it.id }
}
