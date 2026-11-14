package com.pocketgallery.data.compress

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.MediaStoreRow
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

data class CompressOutcome(
    val originalBytes: Long,
    val newBytes: Long,
    val quality: Int,
    val width: Int,
    val height: Int,
    val backupPath: String,
)

/**
 * In-place compression (docs/PLAN.md phase 4): decode → EXIF-fix → downscale
 * ladder → WebP quality ladder (floor 40) → backup original to the app's
 * private dir → overwrite via MediaStore → refresh the DB row from
 * MediaStore so the indexer does NOT see this as a foreign file change and
 * keeps OCR results (boxes are normalized, so they survive the downscale).
 */
class Compressor(
    private val context: Context,
    private val photoDao: PhotoDao,
) {
    val backupDir: File get() = File(context.filesDir, "originals")

    suspend fun compress(photo: PhotoEntity, targetKb: Int): CompressOutcome {
        require(!photo.isVideo) { "Videos are read-only and never compressed" }
        val uri = MediaStoreRow.fileUri(photo.id)
        val original = readBytes(uri)
        val targetBytes = targetKb.coerceAtLeast(20) * 1024L

        // --- backup BEFORE touching the original -------------------------
        backupDir.mkdirs()
        val ext = photo.displayName.substringAfterLast('.', "bin")
        val backup = File(backupDir, "${photo.id}-${System.currentTimeMillis()}.$ext")
        backup.writeBytes(original)

        // --- decode + orient ---------------------------------------------
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(original, 0, original.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Cannot decode ${photo.displayName}" }
        val orientation = readOrientationFromBytes(original)

        // --- ladders ------------------------------------------------------
        var best: Encoded? = null
        for (maxDim in CompressionMath.dimensionsFor(maxOf(bounds.outWidth, bounds.outHeight))) {
            val (w, h) = CompressionMath.downscale(bounds.outWidth, bounds.outHeight, maxDim)
            val sample = CompressionMath.sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDim)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(original, 0, original.size, opts) ?: continue
            val scaled = scaleAndRotate(decoded, w, h, orientation)
            var q = CompressionMath.QUALITY_START
            while (true) {
                val encoded = encodeWebp(scaled, q)
                if (best == null || encoded.bytes < best!!.bytes) {
                    best = Encoded(encoded.bytes, q, scaled.width, scaled.height)
                }
                if (encoded.bytes <= targetBytes) {
                    // Write THIS encoding, not just the tracked best.
                    writeThrough(uri, encoded.bytesArray, original, backup)
                    scaled.recycle()
                    return refreshRow(
                        photo,
                        CompressOutcome(
                            originalBytes = original.size.toLong(),
                            newBytes = encoded.bytes,
                            quality = q,
                            width = scaled.width,
                            height = scaled.height,
                            backupPath = backup.absolutePath,
                        ),
                    )
                }
                val next = CompressionMath.nextQuality(q) ?: break
                q = next
            }
            scaled.recycle()
        }

        // Nothing hit the target: keep the smallest result (floor at q40).
        val fallback = requireNotNull(best) { "No encodable result" }
        // Re-encode the smallest known config for the write (small: last
        // ladder step is already in memory only as sizes; use min quality).
        val (w, h) = CompressionMath.downscale(bounds.outWidth, bounds.outHeight, 384)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = CompressionMath.sampleSizeFor(bounds.outWidth, bounds.outHeight, 384)
        }
        val finalBitmap = BitmapFactory.decodeByteArray(original, 0, original.size, opts)!!
        val finalScaled = scaleAndRotate(finalBitmap, w, h, orientation)
        val finalEncoded = encodeWebp(finalScaled, CompressionMath.QUALITY_FLOOR)
        writeThrough(uri, finalEncoded.bytesArray, original, backup)
        finalScaled.recycle()
        return refreshRow(
            photo,
            CompressOutcome(
                originalBytes = original.size.toLong(),
                newBytes = finalEncoded.bytes,
                quality = CompressionMath.QUALITY_FLOOR,
                width = finalScaled.width,
                height = finalScaled.height,
                backupPath = backup.absolutePath,
            ),
        )
    }

    // --- internals ---------------------------------------------------------

    private data class Encoded(val bytes: Long, val quality: Int, val width: Int, val height: Int)

    private class WebpBytes(val bytesArray: ByteArray) {
        val bytes: Long get() = bytesArray.size.toLong()
    }

    private fun encodeWebp(bitmap: Bitmap, quality: Int): WebpBytes {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, out)
        return WebpBytes(out.toByteArray())
    }

    /** EXIF-fix: bake rotation into pixels; output needs no orientation tag. */
    private fun scaleAndRotate(decoded: Bitmap, w: Int, h: Int, orientation: Int): Bitmap {
        val scaled = if (decoded.width == w && decoded.height == h) {
            decoded
        } else {
            Bitmap.createScaledBitmap(decoded, w, h, true)
        }
        if (scaled !== decoded) decoded.recycle()
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return scaled
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true)
        if (rotated !== scaled) scaled.recycle()
        return rotated
    }

    /**
     * Overwrite in place via MediaStore, carrying over the original's EXIF
     * date fields (orientation is baked into the pixels now).
     */
    private fun writeThrough(uri: Uri, webpBytes: ByteArray, original: ByteArray, backup: File) {
        val temp = File.createTempFile("pg-compress", ".webp", context.cacheDir)
        temp.writeBytes(webpBytes)
        copyExif(original, temp)
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            temp.inputStream().use { it.copyTo(out) }
        } ?: error("Cannot open output stream for $uri")
        temp.delete()
        check(backup.exists())
    }

    /** Copy the date-relevant EXIF tags; orientation stays normal. */
    private fun copyExif(original: ByteArray, target: File) {
        runCatching {
            val src = ExifInterface(ByteArrayInputStream(original))
            val dst = ExifInterface(target.absolutePath)
            for (tag in PRESERVED_TAGS) {
                src.getAttribute(tag)?.let { dst.setAttribute(tag, it) }
            }
            dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            dst.saveAttributes()
        }
    }

    private fun readOrientationFromBytes(bytes: ByteArray): Int = runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_UNDEFINED,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_UNDEFINED)
    private suspend fun refreshRow(photo: PhotoEntity, outcome: CompressOutcome): CompressOutcome {
        val fresh = context.contentResolver.query(
            MediaStoreRow.filesCollection(),
            MediaStoreRow.PROJECTION,
            "_id=?",
            arrayOf(photo.id.toString()),
            null,
        )?.use { c -> if (c.moveToFirst()) MediaStoreRow.Row.fromCursor(c) else null }
        if (fresh != null) {
            // Fresh size/mime/dates from MediaStore; OCR/style/archive state
            // preserved — the indexer will see no file change on next sync.
            val updated = fresh.toEntity().copy(
                styleTag = photo.styleTag,
                ocrStatus = photo.ocrStatus,
                archived = photo.archived,
            )
            photoDao.upsertAll(listOf(updated))
        }
        return outcome
    }

    private fun readBytes(uri: Uri): ByteArray =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Cannot read $uri")

    companion object {
        private val PRESERVED_TAGS = arrayOf(
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
        )
    }
}
