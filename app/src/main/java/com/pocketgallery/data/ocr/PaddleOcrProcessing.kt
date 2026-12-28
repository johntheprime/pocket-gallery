package com.pocketgallery.data.ocr

import java.nio.FloatBuffer
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure preprocessing math for the bundled PaddleOCR ONNX models:
 * - detection: RGB, mean/std normalized, max side resized to a multiple of 32
 * - recognition: RGB crop resized to 48 px high, normalized to [-1, 1]
 */
object PaddlePreprocessor {

    const val DET_MAX_SIDE = 960
    const val REC_HEIGHT = 48

    /**
     * Narrow recognition crops (outWidth near 1) collapse to width 0 in the
     * model's internal `AveragePool(kernel=2, stride=2)` block before `Conv.33`,
     * failing with `Invalid input shape: {1,0}`. Keep a safe minimum width.
     */
    const val MIN_REC_WIDTH = 32
    const val MAX_REC_WIDTH = 4096

    private val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    data class Size(val width: Int, val height: Int)

    data class RecInput(val data: FloatArray, val width: Int)

    /** One recognition crop, expressed in source-pixel coordinates. */
    data class RecCrop(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val width: Int,
    )

    /** A recognition batch: [count, 3, 48, width], with unused width zero-padded per crop. */
    data class RecBatch(val data: FloatArray, val width: Int)

    fun detTargetSize(srcWidth: Int, srcHeight: Int, maxSide: Int = DET_MAX_SIDE): Size {
        require(srcWidth > 0 && srcHeight > 0) { "Invalid image size ${srcWidth}x$srcHeight" }
        require(maxSide >= 32) { "maxSide too small: $maxSide" }
        val scale = min(1f, maxSide.toFloat() / max(srcWidth, srcHeight))
        val maxAligned = (maxSide / 32) * 32
        fun align(value: Float): Int {
            val rounded = (value / 32f).roundToInt().coerceAtLeast(1) * 32
            return rounded.coerceAtMost(maxAligned)
        }
        return Size(align(srcWidth * scale), align(srcHeight * scale))
    }

    /** RGB NCHW tensor for detection, scaled from [pixels] to [outWidth]×[outHeight]. */
    fun detTensor(
        pixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        outWidth: Int,
        outHeight: Int,
    ): FloatArray {
        require(srcWidth > 0 && srcHeight > 0)
        require(pixels.size >= srcWidth * srcHeight)
        require(outWidth > 0 && outHeight > 0)
        val plane = outWidth * outHeight
        val out = FloatArray(3 * plane)
        val scaleX = srcWidth.toFloat() / outWidth
        val scaleY = srcHeight.toFloat() / outHeight
        var dst = 0
        for (y in 0 until outHeight) {
            val sy = ((y + 0.5f) * scaleY - 0.5f).coerceIn(0f, (srcHeight - 1).toFloat())
            val y0 = floor(sy).toInt().coerceIn(0, srcHeight - 1)
            val y1 = (y0 + 1).coerceAtMost(srcHeight - 1)
            val fy = sy - y0
            for (x in 0 until outWidth) {
                val sx = ((x + 0.5f) * scaleX - 0.5f).coerceIn(0f, (srcWidth - 1).toFloat())
                val x0 = floor(sx).toInt().coerceIn(0, srcWidth - 1)
                val x1 = (x0 + 1).coerceAtMost(srcWidth - 1)
                val fx = sx - x0
                val p00 = pixels[y0 * srcWidth + x0]
                val p10 = pixels[y0 * srcWidth + x1]
                val p01 = pixels[y1 * srcWidth + x0]
                val p11 = pixels[y1 * srcWidth + x1]
                val w00 = (1f - fx) * (1f - fy)
                val w10 = fx * (1f - fy)
                val w01 = (1f - fx) * fy
                val w11 = fx * fy
                val r = interpolate(p00, p10, p01, p11, 16, w00, w10, w01, w11) / 255f
                val g = interpolate(p00, p10, p01, p11, 8, w00, w10, w01, w11) / 255f
                val b = interpolate(p00, p10, p01, p11, 0, w00, w10, w01, w11) / 255f
                out[dst] = (r - DET_MEAN[0]) / DET_STD[0]
                out[plane + dst] = (g - DET_MEAN[1]) / DET_STD[1]
                out[2 * plane + dst] = (b - DET_MEAN[2]) / DET_STD[2]
                dst++
            }
        }
        return out
    }

    fun recInputWidth(boxWidth: Int, boxHeight: Int): Int {
        if (boxWidth <= 0 || boxHeight <= 0) return MIN_REC_WIDTH
        val scaled = (boxWidth.toFloat() * REC_HEIGHT / boxHeight).roundToInt()
        return scaled.coerceIn(MIN_REC_WIDTH, MAX_REC_WIDTH)
    }

    /** RGB NCHW tensor for recognition from [left,right) × [top,bottom). */
    fun recTensor(
        pixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): RecInput {
        require(srcWidth > 0 && srcHeight > 0)
        require(pixels.size >= srcWidth * srcHeight)
        val l = left.coerceIn(0, srcWidth - 1)
        val t = top.coerceIn(0, srcHeight - 1)
        val r = right.coerceIn(l + 1, srcWidth)
        val b = bottom.coerceIn(t + 1, srcHeight)
        val outWidth = recInputWidth(r - l, b - t)
        val batch = recBatchTensor(
            pixels,
            srcWidth,
            srcHeight,
            listOf(RecCrop(l, t, r, b, outWidth)),
        )
        return RecInput(batch.data, outWidth)
    }

    /**
     * RGB NCHW batch for recognition: every crop is resized to its own width
     * and height 48, then right-padded with zeros to the widest crop so a whole
     * group runs in one model call (the same padding PaddleOCR's batch
     * recognizer uses).
     */
    fun recBatchTensor(
        pixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        crops: List<RecCrop>,
    ): RecBatch {
        require(srcWidth > 0 && srcHeight > 0)
        require(pixels.size >= srcWidth * srcHeight)
        require(crops.isNotEmpty())
        var batchWidth = 0
        for (crop in crops) {
            require(crop.width > 0) { "Invalid recognition crop width ${crop.width}" }
            if (crop.width > batchWidth) batchWidth = crop.width
        }
        val plane = REC_HEIGHT * batchWidth
        val sampleSize = 3 * plane
        val out = FloatArray(crops.size * sampleSize)
        for ((index, crop) in crops.withIndex()) {
            val l = crop.left.coerceIn(0, srcWidth - 1)
            val t = crop.top.coerceIn(0, srcHeight - 1)
            val r = crop.right.coerceIn(l + 1, srcWidth)
            val b = crop.bottom.coerceIn(t + 1, srcHeight)
            val boxWidth = r - l
            val boxHeight = b - t
            val outWidth = crop.width
            val scaleX = boxWidth.toFloat() / outWidth
            val scaleY = boxHeight.toFloat() / REC_HEIGHT
            val sampleBase = index * sampleSize
            for (y in 0 until REC_HEIGHT) {
                val sy = (t + (y + 0.5f) * scaleY - 0.5f)
                    .coerceIn(t.toFloat(), (b - 1).toFloat())
                val y0 = floor(sy).toInt().coerceIn(t, b - 1)
                val y1 = (y0 + 1).coerceAtMost(b - 1)
                val fy = sy - y0
                val row0 = y0 * srcWidth
                val row1 = y1 * srcWidth
                val dstRow = sampleBase + y * batchWidth
                for (x in 0 until outWidth) {
                    val sx = (l + (x + 0.5f) * scaleX - 0.5f)
                        .coerceIn(l.toFloat(), (r - 1).toFloat())
                    val x0 = floor(sx).toInt().coerceIn(l, r - 1)
                    val x1 = (x0 + 1).coerceAtMost(r - 1)
                    val fx = sx - x0
                    val p00 = pixels[row0 + x0]
                    val p10 = pixels[row0 + x1]
                    val p01 = pixels[row1 + x0]
                    val p11 = pixels[row1 + x1]
                    val w00 = (1f - fx) * (1f - fy)
                    val w10 = fx * (1f - fy)
                    val w01 = (1f - fx) * fy
                    val w11 = fx * fy
                    val rr = interpolate(p00, p10, p01, p11, 16, w00, w10, w01, w11)
                    val gg = interpolate(p00, p10, p01, p11, 8, w00, w10, w01, w11)
                    val bb = interpolate(p00, p10, p01, p11, 0, w00, w10, w01, w11)
                    val dst = dstRow + x
                    out[dst] = (rr / 255f - 0.5f) / 0.5f
                    out[plane + dst] = (gg / 255f - 0.5f) / 0.5f
                    out[2 * plane + dst] = (bb / 255f - 0.5f) / 0.5f
                }
            }
        }
        return RecBatch(out, batchWidth)
    }

    private fun interpolate(
        p00: Int,
        p10: Int,
        p01: Int,
        p11: Int,
        shift: Int,
        w00: Float,
        w10: Float,
        w01: Float,
        w11: Float,
    ): Float {
        val c00 = (p00 ushr shift) and 0xFF
        val c10 = (p10 ushr shift) and 0xFF
        val c01 = (p01 ushr shift) and 0xFF
        val c11 = (p11 ushr shift) and 0xFF
        return c00 * w00 + c10 * w10 + c01 * w01 + c11 * w11
    }
}

/**
 * PaddleOCR DB detection post-processing: threshold the probability map into
 * 8-connected components, score each component, then expand the axis-aligned
 * box with the DB "unclip" distance `area * ratio / perimeter`.
 */
object PaddleOcrDetector {

    const val PIXEL_THRESHOLD = 0.3f
    const val BOX_THRESHOLD = 0.6f
    const val UNCLIP_RATIO = 1.5f

    data class Box(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val score: Float,
    )

    fun detect(
        probability: FloatArray,
        width: Int,
        height: Int,
        pixelThreshold: Float = PIXEL_THRESHOLD,
        boxThreshold: Float = BOX_THRESHOLD,
        unclipRatio: Float = UNCLIP_RATIO,
    ): List<Box> {
        require(width > 0 && height > 0)
        require(probability.size >= width * height)
        val visited = BooleanArray(width * height)
        val stack = IntArray(width * height)
        val boxes = ArrayList<Box>()
        for (startY in 0 until height) {
            for (startX in 0 until width) {
                val start = startY * width + startX
                if (visited[start] || probability[start] <= pixelThreshold) continue
                var top = 0
                stack[top++] = start
                visited[start] = true
                var minX = startX
                var maxX = startX
                var minY = startY
                var maxY = startY
                var count = 0
                var sum = 0f
                while (top > 0) {
                    val index = stack[--top]
                    val y = index / width
                    val x = index - y * width
                    count++
                    sum += probability[index]
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    for (dy in -1..1) {
                        val ny = y + dy
                        if (ny !in 0 until height) continue
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = x + dx
                            if (nx !in 0 until width) continue
                            val ni = ny * width + nx
                            if (!visited[ni] && probability[ni] > pixelThreshold) {
                                visited[ni] = true
                                stack[top++] = ni
                            }
                        }
                    }
                }
                if (count < 3) continue
                val score = sum / count
                if (score < boxThreshold) continue
                val boxWidth = (maxX - minX + 1).toFloat()
                val boxHeight = (maxY - minY + 1).toFloat()
                val perimeter = 2f * (boxWidth + boxHeight)
                if (perimeter <= 0f) continue
                val distance = count * unclipRatio / perimeter
                val left = (minX - distance).coerceAtLeast(0f)
                val topEdge = (minY - distance).coerceAtLeast(0f)
                val right = (maxX + 1 + distance).coerceAtMost(width.toFloat())
                val bottom = (maxY + 1 + distance).coerceAtMost(height.toFloat())
                if (right <= left || bottom <= topEdge) continue
                boxes.add(Box(left, topEdge, right, bottom, score))
            }
        }
        boxes.sortWith(compareBy({ it.top }, { it.left }))
        return boxes
    }
}

/** PaddleOCR CTC output decoding (blank = 0, dictionary = 1..N, space = N+1). */
object PaddleOcrCtc {

    data class Result(val text: String, val confidence: Float)

    fun decode(
        probabilities: FloatBuffer,
        timeSteps: Int,
        classes: Int,
        dictionary: List<String>,
    ): Result {
        require(timeSteps >= 0 && classes > 0)
        require(probabilities.limit() >= timeSteps * classes) {
            "CTC buffer too small: ${probabilities.limit()} < ${timeSteps * classes}"
        }
        val values = FloatArray(timeSteps * classes)
        probabilities.rewind()
        probabilities.get(values)
        return decode(values, 0, timeSteps, classes, dictionary)
    }

    /** Array-backed decode used for batched outputs (one reusable heap scratch buffer). */
    fun decode(
        probabilities: FloatArray,
        offset: Int,
        timeSteps: Int,
        classes: Int,
        dictionary: List<String>,
    ): Result {
        require(timeSteps >= 0 && classes > 0)
        require(offset >= 0 && probabilities.size - offset >= timeSteps * classes) {
            "CTC buffer too small: ${probabilities.size - offset} < ${timeSteps * classes}"
        }
        val text = StringBuilder()
        var confidenceSum = 0f
        var confidenceCount = 0
        var previous = -1
        for (t in 0 until timeSteps) {
            val base = offset + t * classes
            var best = 0
            var bestProb = probabilities[base]
            for (c in 1 until classes) {
                val p = probabilities[base + c]
                if (p > bestProb) {
                    bestProb = p
                    best = c
                }
            }
            if (best != 0 && best != previous) {
                val value = when {
                    best <= dictionary.size -> dictionary[best - 1]
                    best == dictionary.size + 1 -> " "
                    else -> ""
                }
                if (value.isNotEmpty()) {
                    text.append(value)
                    confidenceSum += bestProb
                    confidenceCount++
                }
            }
            previous = best
        }
        return Result(
            text = text.toString().trim(),
            confidence = if (confidenceCount > 0) confidenceSum / confidenceCount else 0f,
        )
    }
}

/** Parses a PaddleOCR `ppocr_keys`-style dictionary file (one character per line). */
fun parsePaddleDictionary(bytes: ByteArray): List<String> {
    var text = String(bytes, Charsets.UTF_8)
    if (text.startsWith("\uFEFF")) text = text.substring(1)
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').toMutableList()
    while (lines.isNotEmpty() && lines.last().isEmpty()) {
        lines.removeAt(lines.lastIndex)
    }
    require(lines.isNotEmpty()) { "dictionary is empty" }
    require(lines.none { it.isEmpty() }) { "dictionary contains empty lines" }
    return lines
}
