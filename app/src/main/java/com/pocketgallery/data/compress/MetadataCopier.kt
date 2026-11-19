package com.pocketgallery.data.compress

import java.io.ByteArrayOutputStream

/**
 * Copies the original JPEG's metadata into the compressed WebP **verbatim**.
 *
 * The old code whitelisted nine EXIF tags through `ExifInterface`, which threw
 * away camera maker notes, lens/exposure data, GPS altitude/time, subsecond
 * and timezone-offset dates, XMP and the ICC profile. Here the EXIF TIFF block
 * (and XMP / ICC segments) are transferred byte-for-byte, so unknown and
 * vendor-specific tags survive too. Only the orientation tag is patched to
 * NORMAL because the rotation is already baked into the pixels.
 *
 * Framework-free so the byte surgery is unit-testable on the JVM. Returns null
 * for formats we cannot extract from (PNG/HEIC); callers fall back to the
 * tag-by-tag `ExifInterface` copy in that case.
 */
object MetadataCopier {

    private val ASCII = Charsets.US_ASCII
    private val EXIF_ID = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0x00, 0x00) // "Exif\0\0"
    private val XMP_ID = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(ASCII)
    private val ICC_ID = "ICC_PROFILE\u0000".toByteArray(ASCII)
    private val TAG_ORIENTATION = 0x0112

    /** WebP with the original's metadata chunks, or null if none could be read. */
    fun copyIntoWebp(webp: ByteArray, original: ByteArray): ByteArray? {
        if (!isWebp(webp)) return null
        val exif = jpegSegment(original, 0xE1, EXIF_ID)?.let(::setOrientationNormal)
        val xmp = jpegSegment(original, 0xE1, XMP_ID)
        val icc = jpegIccProfile(original)
        if (exif == null && xmp == null && icc == null) return null

        var out = webp
        if (icc != null && !hasChunk(out, "ICCP")) out = appendChunk(out, "ICCP", icc)
        if (xmp != null && !hasChunk(out, "XMP ")) out = appendChunk(out, "XMP ", xmp)
        if (exif != null && !hasChunk(out, "EXIF")) out = appendChunk(out, "EXIF", exif)
        return out
    }

    /** Patch IFD0 orientation to 1 without touching any other tag. */
    internal fun setOrientationNormal(tiff: ByteArray): ByteArray {
        if (tiff.size < 8) return tiff
        val little = (tiff[0].toInt() and 0xFF) == 0x49 && (tiff[1].toInt() and 0xFF) == 0x49

        fun u16(off: Int): Int = if (little) {
            (tiff[off].toInt() and 0xFF) or ((tiff[off + 1].toInt() and 0xFF) shl 8)
        } else {
            ((tiff[off].toInt() and 0xFF) shl 8) or (tiff[off + 1].toInt() and 0xFF)
        }

        fun u32(off: Int): Long {
            val b0 = tiff[off].toLong() and 0xFF
            val b1 = tiff[off + 1].toLong() and 0xFF
            val b2 = tiff[off + 2].toLong() and 0xFF
            val b3 = tiff[off + 3].toLong() and 0xFF
            return if (little) {
                b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
            } else {
                (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
            }
        }

        if (u16(2) != 42) return tiff // not a TIFF header
        val ifd0 = u32(4).toInt()
        if (ifd0 <= 0 || ifd0 > tiff.size - 2) return tiff
        val count = u16(ifd0)
        for (i in 0 until count) {
            val entry = ifd0 + 2 + i * 12
            if (entry + 12 > tiff.size) break
            if (u16(entry) == TAG_ORIENTATION) {
                val result = tiff.copyOf()
                if (little) {
                    result[entry + 8] = 1
                    result[entry + 9] = 0
                } else {
                    result[entry + 8] = 0
                    result[entry + 9] = 1
                }
                return result
            }
        }
        return tiff
    }

    /** Payload after [id] in the first JPEG APPn segment matching [marker]. */
    private fun jpegSegment(bytes: ByteArray, marker: Int, id: ByteArray): ByteArray? {
        var found: ByteArray? = null
        forEachJpegSegment(bytes, marker) { payload ->
            if (found == null && payload.size >= id.size &&
                payload.copyOfRange(0, id.size).contentEquals(id)
            ) {
                found = payload.copyOfRange(id.size, payload.size)
            }
        }
        return found
    }

    /** Reassemble segmented APP2 ICC_PROFILE payloads in sequence order. */
    private fun jpegIccProfile(bytes: ByteArray): ByteArray? {
        val parts = HashMap<Int, ByteArray>()
        var total = 0
        forEachJpegSegment(bytes, 0xE2) { payload ->
            if (payload.size <= ICC_ID.size + 2 ||
                !payload.copyOfRange(0, ICC_ID.size).contentEquals(ICC_ID)
            ) return@forEachJpegSegment
            val seq = payload[ICC_ID.size].toInt() and 0xFF
            val count = payload[ICC_ID.size + 1].toInt() and 0xFF
            if (seq < 1 || count < 1) return@forEachJpegSegment
            total = count
            parts[seq] = payload.copyOfRange(ICC_ID.size + 2, payload.size)
        }
        if (parts.isEmpty() || parts.size != total) return null
        val out = ByteArrayOutputStream()
        for (seq in 1..total) parts[seq]?.let(out::write)
        return out.toByteArray()
    }

    private inline fun forEachJpegSegment(
        bytes: ByteArray,
        marker: Int,
        action: (ByteArray) -> Unit,
    ) {
        if (bytes.size < 4 ||
            (bytes[0].toInt() and 0xFF) != 0xFF ||
            (bytes[1].toInt() and 0xFF) != 0xD8
        ) return
        var pos = 2
        while (pos + 4 <= bytes.size) {
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) {
                pos++
                continue
            }
            var m = bytes[pos + 1].toInt() and 0xFF
            while (m == 0xFF && pos + 2 < bytes.size) {
                pos++
                m = bytes[pos + 1].toInt() and 0xFF
            }
            if (m == 0xDA || m == 0xD9) break // compressed data / end of image
            if (m == 0x01 || m in 0xD0..0xD7) {
                pos += 2
                continue
            }
            val len = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            if (len < 2 || pos + 2 + len > bytes.size) break
            val start = pos + 4
            val end = pos + 2 + len
            if (m == marker) action(bytes.copyOfRange(start, end))
            pos = end
        }
    }

    private fun isWebp(b: ByteArray): Boolean =
        b.size >= 12 &&
            b.copyOfRange(0, 4).contentEquals("RIFF".toByteArray(ASCII)) &&
            b.copyOfRange(8, 12).contentEquals("WEBP".toByteArray(ASCII))

    private fun hasChunk(webp: ByteArray, fourcc: String): Boolean {
        val id = fourcc.toByteArray(ASCII)
        var pos = 12
        while (pos + 8 <= webp.size) {
            if (webp.copyOfRange(pos, pos + 4).contentEquals(id)) return true
            val size = le32(webp, pos + 4).toInt()
            if (size < 0 || pos + 8 + size > webp.size) return false
            pos += 8 + size + (size and 1)
        }
        return false
    }

    private fun appendChunk(webp: ByteArray, fourcc: String, data: ByteArray): ByteArray {
        val chunk = ByteArray(8 + data.size + (data.size and 1))
        fourcc.toByteArray(ASCII).copyInto(chunk, 0)
        writeLe32(chunk, 4, data.size.toLong())
        data.copyInto(chunk, 8)
        val out = webp.copyOf(webp.size + chunk.size)
        chunk.copyInto(out, webp.size)
        writeLe32(out, 4, (out.size - 8).toLong()) // RIFF size
        return out
    }

    private fun le32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or
            ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or
            ((b[off + 3].toLong() and 0xFF) shl 24)

    private fun writeLe32(b: ByteArray, off: Int, value: Long) {
        b[off] = (value and 0xFF).toByte()
        b[off + 1] = ((value shr 8) and 0xFF).toByte()
        b[off + 2] = ((value shr 16) and 0xFF).toByte()
        b[off + 3] = ((value shr 24) and 0xFF).toByte()
    }
}
