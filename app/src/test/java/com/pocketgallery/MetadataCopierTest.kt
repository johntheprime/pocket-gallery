package com.pocketgallery

import com.pocketgallery.data.compress.MetadataCopier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Byte-level metadata handover: the whole EXIF block, not a tag whitelist. */
class MetadataCopierTest {

    private val ascii = Charsets.US_ASCII

    private class Le(private val out: ByteArrayOutputStream) {
        fun u16(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }

        fun u32(v: Int) = repeat(4) { out.write((v shr (it * 8)) and 0xFF) }
    }

    /** Small TIFF with orientation=6, a date, and an unknown vendor tag. */
    private fun tiff(): ByteArray {
        val out = ByteArrayOutputStream()
        val le = Le(out)
        out.write('I'.code)
        out.write('I'.code)
        le.u16(42)
        le.u32(8) // IFD0 offset
        le.u16(3) // entries
        le.u16(0x0112); le.u16(3); le.u32(1); le.u16(6); le.u16(0) // orientation = 6
        le.u16(0x9003); le.u16(2); le.u32(20); le.u32(50) // DateTimeOriginal @ 50
        le.u16(0x927C); le.u16(7); le.u32(4); le.u32(70) // MakerNote "VEND" @ 70
        le.u32(0) // next IFD
        assertEquals(50, out.size())
        out.write("2023:01:02 03:04:05\u0000".toByteArray(ascii))
        out.write("VEND".toByteArray(ascii))
        return out.toByteArray()
    }

    private fun jpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(0xD8) // SOI
        fun segment(marker: Int, payload: ByteArray) {
            out.write(0xFF); out.write(marker)
            val len = payload.size + 2
            out.write((len shr 8) and 0xFF)
            out.write(len and 0xFF)
            out.write(payload)
        }
        segment(0xE1, "Exif\u0000\u0000".toByteArray(ascii) + tiff())
        segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta>vendor</x:xmpmeta>".toByteArray(ascii))
        segment(0xE2, "ICC_PROFILE\u0000".toByteArray(ascii) + byteArrayOf(1, 1) + " icc-bytes ".toByteArray(ascii))
        out.write(0xFF); out.write(0xD9) // EOI
        return out.toByteArray()
    }

    private fun le32(v: Int): ByteArray = ByteArray(4) { ((v shr (it * 8)) and 0xFF).toByte() }

    private fun webp(): ByteArray {
        val data = "fake-vp8-bytes".toByteArray(ascii)
        val vp8 = "VP8 ".toByteArray(ascii) + le32(data.size) + data
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(ascii))
        out.write(le32(4 + vp8.size))
        out.write("WEBP".toByteArray(ascii))
        out.write(vp8)
        return out.toByteArray()
    }

    private fun chunkSize(webp: ByteArray, pos: Int): Int =
        (webp[pos].toInt() and 0xFF) or
            ((webp[pos + 1].toInt() and 0xFF) shl 8) or
            ((webp[pos + 2].toInt() and 0xFF) shl 16) or
            ((webp[pos + 3].toInt() and 0xFF) shl 24)

    private fun chunk(webp: ByteArray, fourcc: String): ByteArray? {
        var pos = 12
        while (pos + 8 <= webp.size) {
            if (webp.copyOfRange(pos, pos + 4).contentEquals(fourcc.toByteArray(ascii))) {
                return webp.copyOfRange(pos + 8, pos + 8 + chunkSize(webp, pos + 4))
            }
            pos += 8 + chunkSize(webp, pos + 4) + (chunkSize(webp, pos + 4) and 1)
        }
        return null
    }

    private fun orientation(tiff: ByteArray): Int {
        val ifd0 = tiff[4].toInt() and 0xFF
        val count = tiff[ifd0].toInt() or ((tiff[ifd0 + 1].toInt() and 0xFF) shl 8)
        repeat(count) { i ->
            val e = ifd0 + 2 + i * 12
            val tag = tiff[e].toInt() or ((tiff[e + 1].toInt() and 0xFF) shl 8)
            if (tag == 0x0112) {
                return tiff[e + 8].toInt() or ((tiff[e + 9].toInt() and 0xFF) shl 8)
            }
        }
        error("orientation tag missing")
    }

    @Test
    fun `exif xmp and icc survive verbatim and orientation is normalized`() {
        val result = MetadataCopier.copyIntoWebp(webp(), jpeg())
        assertNotNull(result)

        assertEquals(result!!.size - 8, chunkSize(result, 4))

        val exif = chunk(result, "EXIF")!!
        val text = String(exif, ascii)
        assertTrue(text.contains("2023:01:02 03:04:05"))
        assertTrue("vendor tag must survive byte-for-byte", text.contains("VEND"))
        assertEquals(1, orientation(exif))

        assertTrue(String(chunk(result, "XMP ")!!, ascii).contains("vendor"))
        assertTrue(String(chunk(result, "ICCP")!!, ascii).contains("icc-bytes"))
    }

    @Test
    fun `big endian orientation is patched too`() {
        val out = ByteArrayOutputStream()
        out.write('M'.code); out.write('M'.code)
        out.write(0); out.write(42)
        out.write(0); out.write(0); out.write(0); out.write(8) // IFD0 offset
        out.write(0); out.write(1) // one entry
        out.write(0x01); out.write(0x12) // orientation tag
        out.write(0); out.write(3) // SHORT
        out.write(0); out.write(0); out.write(0); out.write(1) // count
        out.write(0); out.write(6); out.write(0); out.write(0) // value = 6
        out.write(0); out.write(0); out.write(0); out.write(0) // next IFD
        val patched = MetadataCopier.setOrientationNormal(out.toByteArray())
        assertEquals(1, ((patched[18].toInt() and 0xFF) shl 8) or (patched[19].toInt() and 0xFF))
    }

    @Test
    fun `non jpeg source is rejected so the caller can fall back`() {
        assertNull(MetadataCopier.copyIntoWebp(webp(), "not a jpeg".toByteArray(ascii)))
        assertNull(MetadataCopier.copyIntoWebp("not a webp".toByteArray(ascii), jpeg()))
    }
}
