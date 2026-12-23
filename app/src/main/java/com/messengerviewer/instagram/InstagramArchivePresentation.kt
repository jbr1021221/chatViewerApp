package com.messengerviewer.instagram

import com.messengerviewer.Message
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class InstagramPreviewKind { TEXT, REEL, POST, STORY, PHOTO, VIDEO, AUDIO, ATTACHMENT, CALL }

internal fun Message.instagramPreviewKind() = when {
    shareKind == InstagramShareKind.REEL -> InstagramPreviewKind.REEL
    shareKind == InstagramShareKind.POST -> InstagramPreviewKind.POST
    shareKind == InstagramShareKind.STORY -> InstagramPreviewKind.STORY
    !photos.isNullOrEmpty() -> InstagramPreviewKind.PHOTO
    !videos.isNullOrEmpty() -> InstagramPreviewKind.VIDEO
    !effectiveAudioFiles.isNullOrEmpty() -> InstagramPreviewKind.AUDIO
    isAttachmentOmitted -> InstagramPreviewKind.ATTACHMENT
    callDurationSeconds != null -> InstagramPreviewKind.CALL
    else -> InstagramPreviewKind.TEXT
}

private val folderSuffix = Regex("_\\d+$")
private val usernamePattern = Regex("[A-Za-z0-9._]{1,30}")

internal fun instagramUsername(folderName: String): String? = folderName.replace(folderSuffix, "")
    .takeIf { usernamePattern.matches(it) && it.any { char -> char.isLetter() || char == '_' } }

internal fun instagramArchiveDate(
    time: ZonedDateTime,
    today: LocalDate,
    locale: Locale,
    timeline: Boolean,
    todayLabel: String = "",
    yesterdayLabel: String = ""
): String {
    val day = time.toLocalDate()
    val clock = time.format(DateTimeFormatter.ofPattern("h:mm a", locale))
    val label = when {
        day == today -> if (timeline) todayLabel else return clock
        timeline && day == today.minusDays(1) -> yesterdayLabel
        !day.isAfter(today) && !day.isBefore(today.minusDays(7)) ->
            time.format(DateTimeFormatter.ofPattern("EEE", locale))
        day.year == today.year -> time.format(DateTimeFormatter.ofPattern("d MMM", locale))
        else -> time.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
    }
    return if (timeline) "$label $clock".uppercase(locale) else label
}
