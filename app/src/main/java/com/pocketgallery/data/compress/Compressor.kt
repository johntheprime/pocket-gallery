package com.pocketgallery.data.compress

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.MediaOverwrite
import com.pocketgallery.data.media.MediaStoreRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume

data class CompressOutcome(
    val originalBytes: Long,
    val newBytes: Long,
    val quality: Int,
    val width: Int,
    val height: Int,
    /** Display name of the published original, or empty when it was discarded. */
    val backupPath: String,
    val backupId: Long? = null,
    val backupSizeBytes: Long? = null,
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
    // An in-place compress must not forget where an archived photo came from.
    originalRelativePath = original.originalRelativePath,
    // MediaStore may rewrite DATE_TAKEN when the file is overwritten; keep the
    // real capture date both for display and in a dedicated baseline column so
    // later index passes cannot lose it.
    dateTakenMs = original.originalDateTakenMs ?: original.dateTakenMs,
    compressedAtMs = nowMs,
    originalSizeBytes = original.originalSizeBytes ?: outcome.originalBytes,
    originalDateTakenMs = original.originalDateTakenMs ?: original.dateTakenMs,
    // The visible original is a new MediaStore row; keep its link so the
    // viewer can restore or discard it later.
    originalBackupId = outcome.backupId ?: original.originalBackupId,
    originalBackupSizeBytes = outcome.backupSizeBytes ?: original.originalBackupSizeBytes,
    originalBackupName = outcome.backupPath.ifBlank { original.originalBackupName },
)

/** Date fields read from a MediaStore row before an in-place overwrite. */
internal data class MediaDates(val dateTakenMs: Long?, val dateAddedSec: Long?)

/**
 * Capture date to preserve across an in-place write. MediaProvider replaces
 * MediaStore's DATE_TAKEN with the write time, and the compressed copy must
 * still show the original capture date (in the system gallery too). The
 * pre-compression baseline wins; the value currently in MediaStore is the
 * fallback for already-compressed photos, then the value we hold in Room.
 */
internal fun preservedDateTakenMs(baselineMs: Long?, storedMs: Long?, fallbackMs: Long): Long =
    baselineMs ?: storedMs ?: fallbackMs

/** EXIF ASCII timestamp layout. */
private const val EXIF_DATE_PATTERN = "yyyy:MM:dd HH:mm:ss"

/** An EXIF DateTimeOriginal value plus its explicit UTC offset. */
internal data class ExifDate(val dateTime: String, val offset: String)

/**
 * Format [epochMs] for EXIF using [timeZone]'s wall-clock time and offset.
 *
 * MediaProvider re-derives DATE_TAKEN from EXIF. Some versions honour
 * `OffsetTimeOriginal`, others parse the timestamp as device-local time and
 * ignore the offset. Stamping the capture instant in the device's local time
 * round-trips correctly in both cases (a UTC stamp would shift the date by the
 * timezone offset on ROMs that ignore the offset tag).
 */
internal fun exifDateLocal(
    epochMs: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
): ExifDate {
    val format = SimpleDateFormat(EXIF_DATE_PATTERN, Locale.US)
    format.timeZone = timeZone
    val dateTime = format.format(Date(epochMs))
    val totalMinutes = timeZone.getOffset(epochMs) / 60_000
    val sign = if (totalMinutes < 0) "-" else "+"
    val minutes = kotlin.math.abs(totalMinutes)
    val offset = String.format(Locale.US, "%s%02d:%02d", sign, minutes / 60, minutes % 60)
    return ExifDate(dateTime, offset)
}

/**
 * Whether a MediaStore row really holds the dates we asked for. A successful
 * `update()` is not proof (MediaProvider ignores app writes to these indexed
 * columns), so the scan result is checked against this. DATE_TAKEN is compared
 * at second precision because EXIF timestamps have no sub-second part. A null
 * request skips that column; DATE_ADDED is immutable and never requested.
 */
internal fun mediaDatesRestored(
    requestedTakenMs: Long,
    currentTakenMs: Long?,
    requestedAddedSec: Long?,
    currentAddedSec: Long?,
): Boolean = currentTakenMs != null &&
    currentTakenMs / 1000L == requestedTakenMs / 1000L &&
    (requestedAddedSec == null || currentAddedSec == requestedAddedSec)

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
    private val originals: OriginalsRepository,
) {
    val backupDir: File get() = File(context.filesDir, "originals")

    suspend fun compress(
        photo: PhotoEntity,
        targetKb: Int,
        /** Publish the original into the originals album instead of discarding it. */
        retainOriginal: Boolean = true,
    ): CompressOutcome {
        require(!photo.isVideo) { "Videos are read-only and never compressed" }
        checkActive()
        // Re-encoding an already-compressed photo would replace the pristine
        // original with a lossy copy. Keep the first original instead.
        if (photo.compressedAtMs != null) {
            return CompressOutcome(
                originalBytes = photo.originalSizeBytes ?: photo.sizeBytes,
                newBytes = photo.sizeBytes,
                quality = 100,
                width = photo.width,
                height = photo.height,
                backupPath = photo.originalBackupName ?: "",
            )
        }
        val profiler = CompressionProfiler(photo.displayName)
        val uri = MediaStoreRow.itemUri(photo.isVideo, photo.id)
        val original = profiler.time("read") { readBytes(uri) }
        checkActive()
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
        checkActive()

        // --- temporary safety copy BEFORE touching the original ----------
        // The retained original is published as a real MediaStore row; this
        // private copy only covers the window between publishing and the
        // in-place write, and is removed once the write finishes/fails.
        backupDir.mkdirs()
        val ext = photo.displayName.substringAfterLast('.', "bin")
        val backup = File(backupDir, "${photo.id}-${System.currentTimeMillis()}.$ext")
        profiler.time("backup") { backup.writeBytes(original) }
        var published: PublishedOriginal? = null

        /** Publish the original just before the write, so a failed encode leaves nothing behind. */
        suspend fun publishOriginal(): PublishedOriginal? {
            if (!retainOriginal) return null
            published?.let { return it }
            published = profiler.time("publishOriginal") {
                originals.insertOriginal(photo, original)
                    ?: error("Cannot publish the original into the originals album")
            }
            return published
        }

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
        // Once the write starts the original has been replaced. The published
        // album copy (if any) is the user's recoverable original, so it must
        // survive a later failure or cancellation even though this temporary
        // file does not.
        var overwriteStarted = false
        try {
            var best: Encoded? = null
            for (maxDim in CompressionMath.dimensionsFor(decodeTop, startDim)) {
                // Encoding one photo can take seconds; stop at the next rung
                // boundary when the user cancelled the batch.
                checkActive()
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
                    val originalCopy = publishOriginal()
                    overwriteStarted = true
                    val written = writeThrough(photo, uri, chosen.bytesArray, original, profiler)
                    val refreshStart = System.nanoTime()
                    val outcome = refreshRow(
                        photo,
                        CompressOutcome(
                            originalBytes = original.size.toLong(),
                            newBytes = written.bytes,
                            quality = chosen.quality,
                            width = width,
                            height = height,
                            backupPath = originalCopy?.displayName ?: "",
                            backupId = originalCopy?.id,
                            backupSizeBytes = originalCopy?.sizeBytes,
                        ),
                    )
                    profiler.record("refresh", System.nanoTime() - refreshStart)
                    checkActive()
                    restoreDateTaken(uri, photo, written.dateTakenMs)
                    backup.delete()
                    profiler.logTotal()
                    return outcome
                }
                if (best == null || floor.bytes < best.bytes) {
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
            val originalCopy = publishOriginal()
            overwriteStarted = true
            val written = writeThrough(photo, uri, fallback.data, original, profiler)
            val refreshStart = System.nanoTime()
            val outcome = refreshRow(
                photo,
                CompressOutcome(
                    originalBytes = original.size.toLong(),
                    newBytes = written.bytes,
                    quality = fallback.quality,
                    width = fallback.width,
                    height = fallback.height,
                    backupPath = originalCopy?.displayName ?: "",
                    backupId = originalCopy?.id,
                    backupSizeBytes = originalCopy?.sizeBytes,
                ),
            )
            profiler.record("refresh", System.nanoTime() - refreshStart)
            checkActive()
            restoreDateTaken(uri, photo, written.dateTakenMs)
            backup.delete()
            profiler.logTotal()
            return outcome
        } catch (t: Throwable) {
            // No overwrite happened: discard an original we published and the
            // temporary copy, so a failed attempt leaves no hidden storage.
            if (!overwriteStarted) published?.let { originals.discard(it.id) }
            backup.delete()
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
    private suspend fun bestQualityUnder(
        bitmap: Bitmap,
        targetBytes: Long,
        floor: WebpBytes,
        profiler: CompressionProfiler,
    ): WebpBytes {
        var low = CompressionMath.QUALITY_FLOOR
        var high = CompressionMath.QUALITY_START
        var chosen = floor
        while (low < high) {
            checkActive()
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

    /** Final byte count written through MediaStore + the date it preserves. */
    private data class Written(val bytes: Long, val dateTakenMs: Long)

    /**
     * Overwrite in place via MediaStore, carrying over the original's metadata
     * (EXIF/XMP/ICC) byte-for-byte; orientation is baked into the pixels now.
     * Returns the final file size — attached metadata makes it slightly larger
     * than the encoded WebP, and MediaStore reports the file length — plus the
     * capture date the file was stamped with.
     */
    private suspend fun writeThrough(
        photo: PhotoEntity,
        uri: Uri,
        webpBytes: ByteArray,
        original: ByteArray,
        profiler: CompressionProfiler,
    ): Written {
        // Snapshot the dates BEFORE truncating the row: MediaProvider rewrites
        // DATE_TAKEN on the write, and the pre-write value is the fallback when
        // Room has no baseline yet.
        val datesBefore = profiler.time("readDates") { readMediaDates(uri) }
        val dateTaken = preservedDateTakenMs(
            photo.originalDateTakenMs,
            datesBefore.dateTakenMs,
            photo.dateTakenMs,
        )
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
        try {
            // Non-JPEG sources cannot be extracted byte-for-byte; fall back to
            // the tag-by-tag copy so at least the date/camera fields survive.
            if (finalBytes === webpBytes) {
                profiler.time("writeExif") { copyExif(original, temp) }
            }
            // MediaProvider ignores app writes to DATE_TAKEN/DATE_ADDED (see
            // restoreDateTaken), so the file itself must carry a capture date
            // the scanner can extract. Always rewrite the date tags in local
            // time: copied EXIF may lack an offset (or carry another timezone),
            // and a scanner that ignores OffsetTimeOriginal would otherwise
            // recover the wrong instant. Screenshots have no EXIF at all, so
            // this also creates the tags for them.
            profiler.time("stampExif") { stampDateTakenExif(temp, dateTaken) }
            // Last safe cancellation point: after the write starts, the
            // original is replaced and the caller must keep the backup.
            checkActive()
            val written = temp.length()
            profiler.time("writeMediaStore") {
                MediaOverwrite.write(context, uri, temp.readBytes())
            }
            return Written(written, dateTaken)
        } finally {
            temp.delete()
        }
    }

    private fun readMediaDates(uri: Uri): MediaDates = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_ADDED),
            null,
            null,
            null,
        )?.use { c ->
            if (!c.moveToFirst()) return@use MediaDates(null, null)
            val takenIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
            val addedIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
            MediaDates(
                dateTakenMs = takenIdx.takeIf { it >= 0 && !c.isNull(it) }
                    ?.let(c::getLong),
                dateAddedSec = addedIdx.takeIf { it >= 0 && !c.isNull(it) }
                    ?.let(c::getLong),
            )
        }
    }.getOrNull() ?: MediaDates(null, null)

    /**
     * Restore DATE_TAKEN through the media scanner.
     *
     * MediaProvider treats DATE_TAKEN/DATE_ADDED as indexed, read-only columns
     * for apps: logcat shows `Ignoring mutation of datetaken from ...`, and a
     * direct update (even through the IS_PENDING handshake) is a silent no-op.
     * The provider only refreshes DATE_TAKEN when it re-scans the file, reading
     * EXIF DateTimeOriginal (DATE_MODIFIED as fallback for files without EXIF).
     * The compressed file therefore carries the preserved date (see
     * [stampDateTakenExif]) and this forces the re-scan. DATE_ADDED is
     * immutable and is never rewritten by an in-place overwrite, so it needs no
     * restore.
     *
     * Suspending + bounded, so cancelling a batch is not stuck behind a scan
     * that never calls back. Best-effort: a scan that does not finish, or a ROM
     * that refuses it, only logs. The Room row keeps the correct date either
     * way.
     */
    private suspend fun restoreDateTaken(uri: Uri, photo: PhotoEntity, dateTakenMs: Long) {
        val path = mediaFilePath(photo, uri)
        if (path == null) {
            Log.w(TAG, "Could not resolve a file path for $uri; DATE_TAKEN may drift")
            return
        }
        val scanned = withTimeoutOrNull(SCAN_TIMEOUT_MS) { scanFile(path) } ?: false

        val after = readMediaDates(uri)
        if (mediaDatesRestored(dateTakenMs, after.dateTakenMs, null, after.dateAddedSec)) {
            Log.d(TAG, "DATE_TAKEN restored to $dateTakenMs for $path")
            return
        }
        Log.w(
            TAG,
            "DATE_TAKEN is ${after.dateTakenMs} after the scan, wanted $dateTakenMs " +
                "for $path (scanned=$scanned)",
        )
    }

    /** Ask MediaScanner to re-read [path]; completes when the scan callback fires. */
    private suspend fun scanFile(path: String): Boolean = suspendCancellableCoroutine { cont ->
        try {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(path),
                arrayOf(MIME_WEBP),
            ) { _, _ ->
                if (cont.isActive) cont.resume(true)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not start a media scan for $path", t)
            if (cont.isActive) cont.resume(false)
        }
    }

    /** Filesystem path for an item URI, for the media scanner. */
    private fun mediaFilePath(photo: PhotoEntity, uri: Uri): String? {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
            }
        }
        // DATA is deprecated and may be hidden for files we do not own; the
        // indexed relative path and display name point at the same file.
        if (photo.relativePath.isBlank() || photo.displayName.isBlank()) return null
        val relative = photo.relativePath.trim('/')
        return if (relative.isEmpty()) {
            File(Environment.getExternalStorageDirectory(), photo.displayName).absolutePath
        } else {
            File(Environment.getExternalStorageDirectory(), "$relative/${photo.displayName}")
                .absolutePath
        }
    }

    /**
     * Rewrite the file's capture date tags to the preserved instant.
     *
     * The metadata copier keeps the original EXIF byte-for-byte, but the date
     * string there may be in another timezone or lack an offset. A scanner that
     * ignores `OffsetTimeOriginal` (the common case) parses the raw string in
     * device-local time, which would move the photo by the timezone difference.
     * Stamping local wall-clock time plus the matching offset round-trips
     * correctly whether or not the offset is honoured, and also creates the
     * tags for screenshots that have no EXIF at all.
     */
    private fun stampDateTakenExif(file: File, dateTakenMs: Long) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            val stamp = exifDateLocal(dateTakenMs)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, stamp.dateTime)
            exif.setAttribute(ExifInterface.TAG_DATETIME, stamp.dateTime)
            exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, stamp.offset)
            exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, stamp.offset)
            exif.saveAttributes()
        }.onFailure { Log.w(TAG, "Could not stamp the capture date into ${file.name}", it) }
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

    /** Cooperative cancellation between the heavy, non-suspending stages. */
    private suspend fun checkActive() = currentCoroutineContext().ensureActive()

    companion object {
        private const val TAG = "Compressor"

        /** Compressed bytes are always WebP; the scanner needs the right mime. */
        private const val MIME_WEBP = "image/webp"

        /** Upper bound for the media scanner callback during a batch. */
        private const val SCAN_TIMEOUT_MS = 2_000L

        private val PRESERVED_TAGS = arrayOf(
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_OFFSET_TIME,
            ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
        )
    }
}
