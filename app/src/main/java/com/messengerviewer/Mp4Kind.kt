package com.messengerviewer

import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer

/**
 * Tells a video MP4 from a sound-only one (Messenger stores voice notes as .mp4) by reading the
 * track headers in the file's `moov` box, instead of starting Android's media extractor.
 * It reads a few hundred bytes per file, wherever `moov` sits (start or end of the file).
 */
internal object Mp4Kind {
    enum class Kind { VIDEO, SOUND, UNKNOWN }

    /** Random access to the file's bytes; returns how many bytes were read (0 at the end). */
    fun interface Source {
        fun read(position: Long, into: ByteArray, length: Int): Int
    }

    private const val MAX_BOXES = 4096

    /** VIDEO when a track has a video handler and a non-zero width, SOUND when only sound tracks. */
    fun detect(source: Source, fileSize: Long): Kind {
        val moov = findBox(source, 0, fileSize, "moov") ?: return Kind.UNKNOWN
        var sawSound = false
        var boxes = 0
        var trak = moov.first
        while (trak < moov.second && boxes++ < MAX_BOXES) {
            val (size, type, header) = boxHeader(source, trak, moov.second) ?: break
            if (type == "trak") {
                val content = trak + header to trak + size
                val handler = findBox(source, content.first, content.second, "mdia")
                    ?.let { mdia -> findBox(source, mdia.first, mdia.second, "hdlr") }
                    ?.let { hdlr -> fourCc(source, hdlr.first + 8) }
                when (handler) {
                    "vide" -> if (trackWidth(source, content) != 0) return Kind.VIDEO
                    "soun" -> sawSound = true
                }
            }
            trak += size
        }
        return if (sawSound) Kind.SOUND else Kind.UNKNOWN
    }

    /** Reads a document through its file descriptor; UNKNOWN when it cannot be read. */
    fun detect(context: Context, uri: Uri): Kind = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { channel ->
                detect({ position, into, length ->
                    channel.read(ByteBuffer.wrap(into, 0, length), position).coerceAtLeast(0)
                }, channel.size())
            }
        }
    }.getOrNull() ?: Kind.UNKNOWN

    /** Content range (start, end) of the first child box named [name] within [start, end). */
    private fun findBox(source: Source, start: Long, end: Long, name: String): Pair<Long, Long>? {
        var position = start
        var boxes = 0
        while (position < end && boxes++ < MAX_BOXES) {
            val (size, type, header) = boxHeader(source, position, end) ?: return null
            if (type == name) return position + header to position + size
            position += size
        }
        return null
    }

    /** Size, type and header length of the box at [position], or null if it is malformed. */
    private fun boxHeader(source: Source, position: Long, end: Long): Triple<Long, String, Int>? {
        val bytes = ByteArray(16)
        if (readFully(source, position, bytes, 8) < 8) return null
        val buffer = ByteBuffer.wrap(bytes)
        var size = buffer.getInt(0).toLong() and 0xFFFFFFFFL
        val type = String(bytes, 4, 4, Charsets.ISO_8859_1)
        var header = 8
        when (size) {
            1L -> {
                if (readFully(source, position + 8, bytes, 8) < 8) return null
                size = ByteBuffer.wrap(bytes).getLong(0)
                header = 16
            }
            0L -> size = end - position
        }
        if (size < header || position + size > end) return null
        return Triple(size, type, header)
    }

    private fun fourCc(source: Source, position: Long): String? {
        val bytes = ByteArray(4)
        return if (readFully(source, position, bytes, 4) == 4) String(bytes, Charsets.ISO_8859_1) else null
    }

    /** Width from the track header (16.16 fixed point); -1 when it cannot be read. */
    private fun trackWidth(source: Source, trak: Pair<Long, Long>): Int {
        val tkhd = findBox(source, trak.first, trak.second, "tkhd") ?: return -1
        val version = ByteArray(1)
        if (readFully(source, tkhd.first, version, 1) < 1) return -1
        val offset = if (version[0].toInt() == 1) 88 else 76
        val bytes = ByteArray(4)
        if (tkhd.first + offset + 4 > tkhd.second || readFully(source, tkhd.first + offset, bytes, 4) < 4) return -1
        return ByteBuffer.wrap(bytes).getInt(0) ushr 16
    }

    private fun readFully(source: Source, position: Long, into: ByteArray, length: Int): Int {
        var done = 0
        while (done < length) {
            val chunk = ByteArray(length - done)
            val read = source.read(position + done, chunk, chunk.size)
            if (read <= 0) break
            System.arraycopy(chunk, 0, into, done, read)
            done += read
        }
        return done
    }
}
