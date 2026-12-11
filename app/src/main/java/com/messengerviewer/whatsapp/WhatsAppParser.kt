package com.messengerviewer.whatsapp

import java.io.BufferedReader
import java.io.Reader
import java.text.SimpleDateFormat
import java.util.*

object WhatsAppParser {

    // WhatsApp exports may place a nonbreaking space before the day period.
    private val US_DAY_PERIOD = Regex("""[\s\u00A0\u202F]*([aApP][mM])$""")
    private val US_REGEX = Regex(
        """^\[?(\d{1,2}/\d{1,2}/\d{2,4}),\s*(\d{1,2}:\d{2}(?::\d{2})?[\s\u00A0\u202F]*[aApP][mM])\]?\s*-\s*(.+)$"""
    )

    // EU: DD/MM/YYYY, HH:MM  or  DD/MM/YY, HH:MM
    private val EU_REGEX = Regex(
        """^\[?(\d{1,2}/\d{1,2}/\d{2,4}),\s*(\d{2}:\d{2}(?::\d{2})?)\]?\s*-\s*(.+)$"""
    )

    // "SenderName: message body"
    private val SENDER_REGEX = Regex("""^([^:]+):\s(.+)$""", RegexOption.DOT_MATCHES_ALL)

    // "filename.ext (file attached)"
    private val MEDIA_REGEX = Regex("""^(.+) \(file attached\)$""")

    private val AUDIO_EXTS = setOf("opus", "mp3", "m4a", "aac", "ogg", "wav")
    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif")
    private val VIDEO_EXTS = setOf("mp4", "mov", "avi", "3gp")

    fun parse(reader: Reader, exportFileName: String = ""): WhatsAppConversation {
        val lines = BufferedReader(reader).readLines()
        val messages = mutableListOf<WhatsAppMessage>()
        val participants = linkedSetOf<String>()

        var curTs = 0L
        var curSender = ""
        var curContent = StringBuilder()
        var curIsSystem = false

        fun flush() {
            if (curTs == 0L) return
            val raw = curContent.toString().trim()
            if (raw.isEmpty()) return

            val mediaMatch = MEDIA_REGEX.matchEntire(raw)
            val mediaFile = mediaMatch?.groupValues?.get(1)
            val mediaType = if (mediaFile != null) detectMediaType(mediaFile) else WhatsAppMediaType.NONE

            messages.add(
                WhatsAppMessage(
                    timestamp = curTs,
                    senderName = curSender,
                    textContent = if (mediaFile != null) null else raw,
                    mediaFileName = mediaFile,
                    mediaType = mediaType,
                    isSystem = curIsSystem
                )
            )
        }

        for (line in lines) {
            val (matched, usFormat) = matchLine(line)
            if (matched != null) {
                flush()

                val dateStr = matched.groupValues[1]
                val timeStr = matched.groupValues[2]
                val rest    = matched.groupValues[3].trim()

                curTs = if (usFormat) parseUs(dateStr, timeStr) else parseEu(dateStr, timeStr)
                curContent = StringBuilder()

                val senderMatch = SENDER_REGEX.matchEntire(rest)
                if (senderMatch != null) {
                    curSender = senderMatch.groupValues[1].trim()
                    curContent.append(senderMatch.groupValues[2])
                    curIsSystem = false
                    if (curSender.isNotEmpty()) participants.add(curSender)
                } else {
                    curSender = ""
                    curContent.append(rest)
                    curIsSystem = true
                }
            } else if (curTs > 0L) {
                // Continuation of previous message
                curContent.append("\n").append(line)
            }
        }
        flush()

        return WhatsAppConversation(
            participants = participants.toList(),
            messages = messages,
            exportFileName = exportFileName
        )
    }

    private fun matchLine(line: String): Pair<MatchResult?, Boolean> {
        val us = US_REGEX.matchEntire(line)
        if (us != null) return us to true
        val eu = EU_REGEX.matchEntire(line)
        return eu to false
    }

    private fun detectMediaType(fileName: String): WhatsAppMediaType {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            ext in AUDIO_EXTS  -> WhatsAppMediaType.AUDIO
            ext in IMAGE_EXTS  -> WhatsAppMediaType.IMAGE
            ext in VIDEO_EXTS  -> WhatsAppMediaType.VIDEO
            else               -> WhatsAppMediaType.DOCUMENT
        }
    }

    private fun parseUs(dateStr: String, timeStr: String): Long {
        val formats = listOf("M/d/yy, h:mm a", "M/d/yyyy, h:mm a", "M/d/yy, h:mm:ss a", "M/d/yyyy, h:mm:ss a")
        val normalizedTime = timeStr.replace(US_DAY_PERIOD, " $1")
        val combined = "$dateStr, $normalizedTime"
        for (fmt in formats) {
            try {
                return SimpleDateFormat(fmt, Locale.US).parse(combined)?.time ?: continue
            } catch (_: Exception) {}
        }
        return 0L
    }

    private fun parseEu(dateStr: String, timeStr: String): Long {
        val formats = listOf("dd/MM/yy, HH:mm", "dd/MM/yyyy, HH:mm", "dd/MM/yy, HH:mm:ss", "dd/MM/yyyy, HH:mm:ss")
        val combined = "$dateStr, $timeStr"
        for (fmt in formats) {
            try {
                return SimpleDateFormat(fmt, Locale.US).parse(combined)?.time ?: continue
            } catch (_: Exception) {}
        }
        return 0L
    }

    fun getSummary(reader: Reader, exportFileName: String, fileUri: android.net.Uri, folderUri: android.net.Uri): WhatsAppConversationSummary {
        val conv = parse(reader, exportFileName)
        val contactName = extractContactName(exportFileName)
        val contactInitial = contactName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        val lastNonSystem = conv.messages.lastOrNull { !it.isSystem }
        val preview = buildPreview(lastNonSystem)
        return WhatsAppConversationSummary(
            contactName = contactName,
            contactInitial = contactInitial,
            fileUri = fileUri,
            folderUri = folderUri,
            messageCount = conv.messages.count { !it.isSystem },
            lastMessage = preview,
            lastTimestamp = lastNonSystem?.timestamp ?: 0L,
            participantNames = conv.participants
        )
    }

    fun extractContactName(fileName: String): String =
        fileName.removeSuffix(".txt").removePrefix("WhatsApp Chat with ").trim()

    private fun buildPreview(msg: WhatsAppMessage?): String = when {
        msg == null                             -> ""
        msg.textContent != null                 -> msg.textContent!!.take(80)
        msg.mediaType == WhatsAppMediaType.AUDIO -> "🎤 Voice message"
        msg.mediaType == WhatsAppMediaType.IMAGE -> "📷 Photo"
        msg.mediaType == WhatsAppMediaType.VIDEO -> "🎥 Video"
        msg.mediaType == WhatsAppMediaType.DOCUMENT -> "📄 Document"
        else                                    -> ""
    }

    /** Build chat items with date headers and system message separation. */
    fun buildChatItems(messages: List<WhatsAppMessage>, myName: String): List<WhatsAppChatItem> {
        val items = mutableListOf<WhatsAppChatItem>()
        var lastDateLabel = ""
        val dateFmt = SimpleDateFormat("MMMM d, yyyy", Locale.getDefault())

        for (msg in messages) {
            val dateLabel = if (msg.timestamp > 0L) dateFmt.format(Date(msg.timestamp)) else ""
            if (dateLabel.isNotEmpty() && dateLabel != lastDateLabel) {
                items.add(WhatsAppChatItem.DateHeader(dateLabel))
                lastDateLabel = dateLabel
            }
            if (msg.isSystem) {
                items.add(WhatsAppChatItem.SystemMessage(msg.textContent ?: ""))
            } else {
                val isSent = myName.isNotEmpty() && msg.senderName.equals(myName, ignoreCase = true)
                items.add(WhatsAppChatItem.MessageItem(msg, isSent))
            }
        }
        return items
    }
}
