package com.messengerviewer.unified

import java.security.MessageDigest

/** One instance per source parse. Counters distinguish identical rows in that source. */
internal class UnifiedMessageIds(private val sourceId: String) {
    private val digest = MessageDigest.getInstance("SHA-256")
    private val occurrences = mutableMapOf<String, Int>()

    fun next(timestampKey: String, sender: String, text: String?, attachment: String?, unsent: Boolean = false): String {
        val fields = listOf(timestampKey, sender, text, attachment, unsent.toString())
        for (field in fields) {
            // Length prefixes keep null, empty, and delimiter-containing values distinct.
            if (field == null) {
                digest.update(0)
            } else {
                digest.update(1)
                val bytes = field.toByteArray(Charsets.UTF_8)
                for (shift in 24 downTo 0 step 8) digest.update((bytes.size ushr shift).toByte())
                digest.update(bytes)
            }
        }
        val bytes = digest.digest()
        val hex = "0123456789abcdef"
        val key = buildString(bytes.size * 2) {
            for (byte in bytes) {
                val value = byte.toInt() and 0xff
                append(hex[value ushr 4])
                append(hex[value and 0x0f])
            }
        }
        val occurrence = (occurrences[key] ?: 0) + 1
        occurrences[key] = occurrence
        return "$sourceId:$key:$occurrence"
    }
}
