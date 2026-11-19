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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
 * Merge the freshly queried MediaStore row with what was actually written.
 * Right after `openOutputStream` closes, MediaProvider (observed on MIUI) may
 * still return the old size/dimensions/date — using them left the grid showing
 * the pre-compression size and the indexer treated the photo as a foreign
 * change (dropping OCR). The bytes and dimensions we wrote are authoritative,
 * and DATE_MODIFIED is truncated to whole seconds like MediaStore does.
 */
internal fun compressedEntity(
    original: PhotoEntity,
    fresh: PhotoEntity,
    outcome: CompressOutcome,
    nowMs: Long,
): PhotoEntity = fresh.copy(
    width = outcome.width,
    height = outcome.height,
    sizeBytes = outcome.newBytes,
    dateModifiedMs = (nowMs / 1000L) * 1000L,
    // User/derived state survives an in-place rewrite.
    styleTag = original.styleTag,
    ocrStatus = original.ocrStatus,
    archived = original.archived,
    // MediaStore may rewrite DATE_TAKEN when the file is overwritten; keep the
    // real capture date both for display and in a dedicated baseline column so
    // later index passes cannot lose it.
    dateTakenMs = original.originalDateTakenMs ?: original.dateTakenMs,
    compressedAtMs = nowMs,
    originalSizeBytes = original.originalSizeBytes ?: outcome.originalBytes,
    originalDateTakenMs = original.originalDateTakenMs ?: original.dateTakenMs,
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

    suspend fun compress(
        photo: PhotoEntity,
        targetKb: Int,
        /** Keep the pre-compression backup after a successful write. */
        keepOriginal: Boolean = true,
    ): CompressOutcome {
        require(!photo.isVideo) { "Videos are read-only and never compressed" }
        val profiler = CompressionProfiler(photo.displayName)
        val uri = MediaStoreRow.itemUri(photo.isVideo, photo.id)
        val original = profiler.time("read") { readBytes(uri) }
        val targetBytes = targetKb.coerceAtLeast(20) * 1024L

        // Already within the target: do not re-encode, rewrite the file, or
        // create a backup. Re-compressing a small photo only loses quality.
        if (original.size <= targetBytes) {
            profiler.logTotal()
            return CompressOutcome(
                originalBytes = original.size.toLong(),
                newBytes = original.size.toLong(),
                quality = 100,
                width = photo.width,
                height = photo.height,
                backupPath = "",
            )
        }

        // --- decode + orient ---------------------------------------------
        // Validate the file before writing a backup, so an undecodable photo
        // leaves no stray files behind.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        profiler.time("bounds") { BitmapFactory.decodeByteArray(original, 0, original.size, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Cannot decode ${photo.displayName}" }
        val orientation = profiler.time("exifRead") { readOrientationFromBytes(original) }

        // --- backup BEFORE touching the original -------------------------
        backupDir.mkdirs()
        val ext = photo.displayName.substringAfterLast('.', "bin")
        val backup = File(backupDir, "${photo.id}-${System.currentTimeMillis()}.$ext")
        profiler.time("backup") { backup.writeBytes(original) }

        // --- ladders ------------------------------------------------------
        // Start where the target can plausibly be met: encoding a 16 MP photo
        // top-down took ~55 s before failing on device. Everything below this
        // rung is tried when the estimate was too optimistic.
        val boundsMax = maxOf(bounds.outWidth, bounds.outHeight)
        // Cap the decode itself: a 50 MP original must never materialise as a
        // full-size bitmap (memory spike froze the app and triggered the OS
        // kill suggestion).
        val decodeTop = CompressionMath.decodeCap(boundsMax)
        val startDim = CompressionMath.firstDimensionFor(
            bounds.outWidth,
            bounds.outHeight,
            targetBytes,
        )
        // A write can fail after the backup was created (MediaStore permission
        // denials, OOM). Only keep the backup once the original was replaced;
        // otherwise failed attempts leave 10 MB orphan files behind.
        var wrote = false
        try {
            var best: Encoded? = null
            for (maxDim in CompressionMath.dimensionsFor(decodeTop, startDim)) {
                val (w, h) = CompressionMath.downscale(bounds.outWidth, bounds.outHeight, maxDim)
                val sample = CompressionMath.sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDim)
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = profiler.time("decode") {
                    BitmapFactory.decodeByteArray(original, 0, original.size, opts)
                } ?: continue
                val scaled = profiler.time("scale") { scaleAndRotate(decoded, w, h, orientation) }
                val width = scaled.width
                val height = scaled.height
                // Encode the quality floor first. If even that is too large,
                // this dimension cannot hit the target: remember the smallest
                // result and move on instead of walking all twelve qualities.
                val floor = profiler.time("webpFloor") {
                    encodeWebp(scaled, CompressionMath.QUALITY_FLOOR)
                }
                if (floor.bytes <= targetBytes) {
                    val chosen = bestQualityUnder(scaled, targetBytes, floor, profiler)
                    scaled.recycle()
                    val written = writeThrough(uri, chosen.bytesArray, original, backup, profiler)
                    wrote = true
                    val refreshStart = System.nanoTime()
                    val outcome = refreshRow(
                        photo,
                        CompressOutcome(
                            originalBytes = original.size.toLong(),
                            newBytes = written,
                            quality = chosen.quality,
                            width = width,
                            height = height,
                            backupPath = backup.absolutePath,
                        ),
                    )
                    profiler.record("refresh", System.nanoTime() - refreshStart)
                    if (!keepOriginal) backup.delete()
                    profiler.logTotal()
                    return outcome
                }
                if (best == null || floor.bytes < best!!.bytes) {
                    best = Encoded(
                        bytes = floor.bytes,
                        quality = CompressionMath.QUALITY_FLOOR,
                        width = width,
                        height = height,
                        data = floor.bytesArray,
                    )
                }
                scaled.recycle()
            }

            // Nothing hit the target: write the smallest result actually
            // encoded (the old code re-encoded a fixed 384 px rung).
            val fallback = requireNotNull(best) { "No encodable result" }
            val written = writeThrough(uri, fallback.data, original, backup, profiler)
            wrote = true
            val refreshStart = System.nanoTime()
            val outcome = refreshRow(
                photo,
                CompressOutcome(
                    originalBytes = original.size.toLong(),
                    newBytes = written,
                    quality = fallback.quality,
                    width = fallback.width,
                    height = fallback.height,
                    backupPath = backup.absolutePath,
                ),
            )
            profiler.record("refresh", System.nanoTime() - refreshStart)
            if (!keepOriginal) backup.delete()
            profiler.logTotal()
            return outcome
        } catch (t: Throwable) {
            // The original is still untouched when no write happened.
            if (!wrote) backup.delete()
            profiler.logTotal()
            throw t
        }
    }

    // --- internals ---------------------------------------------------------

    private data class Encoded(
        val bytes: Long,
        val quality: Int,
        val width: Int,
        val height: Int,
        val data: ByteArray,
    )

    private class WebpBytes(val bytesArray: ByteArray, val quality: Int) {
        val bytes: Long get() = bytesArray.size.toLong()
    }

    private fun encodeWebp(bitmap: Bitmap, quality: Int): WebpBytes {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, out)
        return WebpBytes(out.toByteArray(), quality)
    }

    /**
     * Highest quality on the 5-point grid that still fits [targetBytes],
     * assuming the quality floor already fits. WebP size grows with quality,
     * so a binary search needs ~4 encodes instead of the old linear ladder.
     */
    private fun bestQualityUnder(
        bitmap: Bitmap,
        targetBytes: Long,
        floor: WebpBytes,
        profiler: CompressionProfiler,
    ): WebpBytes {
        var low = CompressionMath.QUALITY_FLOOR
        var high = CompressionMath.QUALITY_START
        var chosen = floor
        while (low < high) {
            val mid = ((low + high + 1) / 2 / CompressionMath.QUALITY_STEP) *
                CompressionMath.QUALITY_STEP
            if (mid <= low) break
            val encoded = profiler.time("webpSearch") { encodeWebp(bitmap, mid) }
            if (encoded.bytes <= targetBytes) {
                chosen = encoded
                low = mid
            } else {
                high = mid - CompressionMath.QUALITY_STEP
            }
        }
        return chosen
    }

    /**
     * Whether this app can actually open the item for writing. Checking
     * `MANAGE_MEDIA` alone is not enough: some OEM builds report the special
     * access as granted while MediaProvider still rejects the write. Probing
     * `rw` (which does not truncate) tells us whether the fast path works.
     */
    suspend fun canWrite(photo: PhotoEntity): Boolean = withContext(Dispatchers.IO) {
        if (photo.isVideo) return@withContext false
        val uri = MediaStoreRow.itemUri(photo.isVideo, photo.id)
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { }
        }.isSuccess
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
     * Overwrite in place via MediaStore, carrying over the original's metadata
     * (EXIF/XMP/ICC) byte-for-byte; orientation is baked into the pixels now.
     * Returns the final file size — attached metadata makes it slightly larger
     * than the encoded WebP, and MediaStore reports the file length.
     */
    private fun writeThrough(
        uri: Uri,
        webpBytes: ByteArray,
        original: ByteArray,
        backup: File,
        profiler: CompressionProfiler,
    ): Long {
        // Transfer the original's EXIF TIFF block, XMP and ICC profile
        // byte-for-byte instead of re-encoding nine whitelisted tags. Camera
        // maker notes, lens/exposure data, GPS and subsecond/offset dates all
        // survive; only orientation is patched (rotation is baked into pixels).
        val finalBytes = profiler.time("metadata") {
            MetadataCopier.copyIntoWebp(webpBytes, original)
        } ?: webpBytes
        val temp = profiler.time("writeTemp") {
            File.createTempFile("pg-compress", ".webp", context.cacheDir).also {
                it.writeBytes(finalBytes)
            }
        }
        // Non-JPEG sources cannot be extracted byte-for-byte; fall back to the
        // tag-by-tag copy so at least the date/camera fields survive.
        if (finalBytes === webpBytes) {
            profiler.time("writeExif") { copyExif(original, temp) }
        }
        val written = temp.length()
        profiler.time("writeMediaStore") {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                temp.inputStream().use { it.copyTo(out) }
            } ?: error("Cannot open output stream for $uri")
        }
        temp.delete()
        check(backup.exists())
        return written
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
            photoDao.upsertAll(
                listOf(compressedEntity(photo, fresh.toEntity(), outcome, System.currentTimeMillis())),
            )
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
