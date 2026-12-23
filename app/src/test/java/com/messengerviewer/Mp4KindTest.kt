package com.messengerviewer

import com.messengerviewer.Mp4Kind.Kind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class Mp4KindTest {
    private fun box(type: String, vararg children: ByteArray): ByteArray {
        val body = children.fold(ByteArray(0)) { acc, b -> acc + b }
        return ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray(Charsets.ISO_8859_1)).put(body).array()
    }

    private fun largeBox(type: String, body: ByteArray): ByteArray =
        ByteBuffer.allocate(16 + body.size).putInt(1).put(type.toByteArray(Charsets.ISO_8859_1))
            .putLong(16L + body.size).put(body).array()

    private fun raw(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    /** tkhd version 0: 76 bytes up to width, then width and height in 16.16. */
    private fun tkhd(width: Int, version: Int = 0): ByteArray {
        val prefix = if (version == 1) 88 else 76
        val b = ByteBuffer.allocate(prefix + 8)
        b.put(0, version.toByte())
        b.putInt(prefix, width shl 16)
        b.putInt(prefix + 4, 240 shl 16)
        return box("tkhd", b.array())
    }

    private fun hdlr(handler: String) =
        box("hdlr", ByteArray(8) + handler.toByteArray(Charsets.ISO_8859_1) + ByteArray(12))

    private fun trak(handler: String, width: Int = 0, version: Int = 0) =
        box("trak", tkhd(width, version), box("mdia", box("mdhd", ByteArray(24)), hdlr(handler)))

    private fun file(vararg boxes: ByteArray): ByteArray = ByteArrayOutputStream().apply { boxes.forEach { write(it) } }.toByteArray()

    private fun kind(bytes: ByteArray) = Mp4Kind.detect({ position, into, length ->
        if (position >= bytes.size) 0 else {
            val n = minOf(length.toLong(), bytes.size - position).toInt()
            System.arraycopy(bytes, position.toInt(), into, 0, n); n
        }
    }, bytes.size.toLong())

    private val ftyp = box("ftyp", "isom".toByteArray() + ByteArray(8))
    private val mdat = box("mdat", ByteArray(5000))

    @Test fun videoWithSound() {
        assertEquals(Kind.VIDEO, kind(file(ftyp, box("moov", box("mvhd", ByteArray(100)), trak("soun"), trak("vide", 320)), mdat)))
    }

    @Test fun soundOnlyIsAVoiceNote() {
        assertEquals(Kind.SOUND, kind(file(ftyp, box("moov", box("mvhd", ByteArray(100)), trak("soun")), mdat)))
    }

    @Test fun moovAfterTheMediaData() {
        assertEquals(Kind.VIDEO, kind(file(ftyp, mdat, box("moov", trak("vide", 640)))))
        assertEquals(Kind.SOUND, kind(file(ftyp, mdat, box("moov", trak("soun")))))
    }

    @Test fun largeSizeBoxes() {
        assertEquals(Kind.VIDEO, kind(file(ftyp, largeBox("mdat", ByteArray(300)), box("moov", trak("vide", 1280, version = 1)))))
    }

    @Test fun videoTrackWithoutWidthDoesNotCountAsVideo() {
        assertEquals(Kind.SOUND, kind(file(ftyp, box("moov", trak("vide", 0), trak("soun")))))
    }

    @Test fun missingOrBrokenFilesAreUnknown() {
        assertEquals(Kind.UNKNOWN, kind(file(ftyp, mdat)))
        assertEquals(Kind.UNKNOWN, kind(ByteArray(0)))
        assertEquals(Kind.UNKNOWN, kind(raw(0, 0, 0, 100, 'm'.code, 'o'.code, 'o'.code, 'v'.code)))
        assertEquals(Kind.UNKNOWN, kind(raw(0, 0, 0, 2, 'f'.code, 't'.code, 'y'.code, 'p'.code)))
    }
}
