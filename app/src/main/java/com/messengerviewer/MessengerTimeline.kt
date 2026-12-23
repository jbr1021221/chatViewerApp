package com.messengerviewer

import com.messengerviewer.unified.ChatPlatform
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal fun buildMessengerTimeline(
    messages: List<Message>,
    owner: String,
    platform: ChatPlatform,
    folder: String,
    starred: Set<Long>,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    instagramDateLabel: ((java.time.ZonedDateTime) -> String)? = null
): List<ChatItem> {
    val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    val timeFormat = DateTimeFormatter.ofPattern("h:mm a", locale)
    var previousDay: java.time.LocalDate? = null
    var previousTime: Long? = null
    var dayLabel = ""
    return buildList {
        for (message in messages) {
            val time = message.effectiveTimestamp
            if (time > 0) {
                val dateTime = Instant.ofEpochMilli(time).atZone(zone)
                val day = dateTime.toLocalDate()
                val startsDay = day != previousDay
                if (startsDay) dayLabel = day.format(dayFormat)
                if (startsDay || (platform == ChatPlatform.MESSENGER &&
                        previousTime?.let { time - it >= 30 * 60 * 1000L } == true) ||
                    (instagramDateLabel != null && previousTime?.let { time - it > 60 * 60 * 1000L } == true)) {
                    val label = when {
                        instagramDateLabel != null -> instagramDateLabel(dateTime)
                        platform != ChatPlatform.MESSENGER -> dayLabel
                        startsDay -> "$dayLabel · ${dateTime.format(timeFormat)}"
                        else -> dateTime.format(timeFormat)
                    }
                    add(ChatItem.DateHeader(label, dayLabel))
                }
                previousDay = day
                previousTime = time
            }
            val sender = message.effectiveSenderName
            val isSent = owner.isNotBlank() && sender.equals(owner, ignoreCase = true)
            add(ChatItem.MessageItem(message, isSent, sender.firstOrNull()?.toString() ?: "?", folder, time in starred))
        }
    }
}

internal fun isStandaloneMessengerEmoji(text: String): Boolean {
    val codePoints = text.trim().codePoints().toArray()
    val emoji = codePoints.count { it in 0x1F000..0x1FAFF || it in 0x2600..0x27BF }
    return emoji in 1..4 && codePoints.all {
        it in 0x1F000..0x1FAFF || it in 0x2600..0x27BF || it == 0xFE0F || it == 0x200D
    }
}

internal fun exactTimelinePosition(items: List<ChatItem>, message: Message): Int =
    items.indexOfFirst { it is ChatItem.MessageItem && it.message === message }
