package com.pocketgallery

import com.pocketgallery.data.ocr.PaddleOcrCtc
import com.pocketgallery.data.ocr.PaddleOcrDetector
import com.pocketgallery.data.ocr.PaddlePreprocessor
import com.pocketgallery.data.ocr.parsePaddleDictionary
import java.nio.FloatBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleOcrProcessingTest {

    @Test
    fun `det target size aligns to 32 and caps at max side`() {
        assertEquals(
            PaddlePreprocessor.Size(448, 960),
            PaddlePreprocessor.detTargetSize(1080, 2400, maxSide = 960),
        )
        assertEquals(
            PaddlePreprocessor.Size(96, 64),
            PaddlePreprocessor.detTargetSize(100, 50, maxSide = 960),
        )
        assertEquals(
            PaddlePreprocessor.Size(32, 32),
            PaddlePreprocessor.detTargetSize(1, 1, maxSide = 960),
        )
    }

    @Test
    fun `det tensor is RGB NCHW normalized with ImageNet stats`() {
        val red = 0xFFFF0000.toInt()
        val out = PaddlePreprocessor.detTensor(
            pixels = intArrayOf(red),
            srcWidth = 1,
            srcHeight = 1,
            outWidth = 1,
            outHeight = 1,
        )
        assertEquals(3, out.size)
        assertEquals((1f - 0.485f) / 0.229f, out[0], 1e-4f)
        assertEquals((0f - 0.456f) / 0.224f, out[1], 1e-4f)
        assertEquals((0f - 0.406f) / 0.225f, out[2], 1e-4f)
    }

    @Test
    fun `rec tensor resizes to model height and normalizes to minus one one`() {
        val white = PaddlePreprocessor.recTensor(
            pixels = intArrayOf(0xFFFFFFFF.toInt()),
            srcWidth = 1,
            srcHeight = 1,
            left = 0,
            top = 0,
            right = 1,
            bottom = 1,
        )
        val h = PaddlePreprocessor.REC_HEIGHT
        assertEquals(PaddlePreprocessor.MIN_REC_WIDTH, white.width)
        assertEquals(3 * h * white.width, white.data.size)
        assertEquals(1f, white.data[0], 1e-5f)
        assertEquals(1f, white.data[h * h], 1e-5f)
        assertEquals(1f, white.data[2 * h * h], 1e-5f)

        val black = PaddlePreprocessor.recTensor(
            pixels = intArrayOf(0xFF000000.toInt()),
            srcWidth = 1,
            srcHeight = 1,
            left = 0,
            top = 0,
            right = 1,
            bottom = 1,
        )
        assertEquals(-1f, black.data[0], 1e-5f)
        assertEquals(
            2 * PaddlePreprocessor.REC_HEIGHT,
            PaddlePreprocessor.recInputWidth(100, 50),
        )
        assertEquals(PaddlePreprocessor.MAX_REC_WIDTH, PaddlePreprocessor.recInputWidth(10000, 1))
    }

    @Test
    fun `very narrow crops keep minimum width to avoid collapsed pool shape`() {
        assertEquals(
            PaddlePreprocessor.MIN_REC_WIDTH,
            PaddlePreprocessor.recInputWidth(2, 200),
        )
        assertEquals(
            PaddlePreprocessor.MIN_REC_WIDTH,
            PaddlePreprocessor.recInputWidth(1, 1000),
        )
        // 1px-wide vertical sliver padded into a 4px-wide image.
        val pixels = IntArray(4 * 200) { 0xFF808080.toInt() }
        val input = PaddlePreprocessor.recTensor(
            pixels = pixels,
            srcWidth = 4,
            srcHeight = 200,
            left = 1,
            top = 0,
            right = 3,
            bottom = 200,
        )
        assertTrue(input.width >= PaddlePreprocessor.MIN_REC_WIDTH)
        assertEquals(3 * PaddlePreprocessor.REC_HEIGHT * input.width, input.data.size)
    }

    @Test
    fun `rec batch right pads shorter crops with zeros and matches single tensors`() {
        val srcWidth = 40
        val srcHeight = 24
        val pixels = IntArray(srcWidth * srcHeight) { index ->
            val r = (index * 37) and 0xFF
            val g = (index * 73) and 0xFF
            val b = (index * 113) and 0xFF
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val narrow = PaddlePreprocessor.RecCrop(2, 3, 12, 10, 0).let {
            it.copy(width = PaddlePreprocessor.recInputWidth(it.right - it.left, it.bottom - it.top))
        }
        val wide = PaddlePreprocessor.RecCrop(4, 2, 36, 20, 0).let {
            it.copy(width = PaddlePreprocessor.recInputWidth(it.right - it.left, it.bottom - it.top))
        }
        assertTrue(narrow.width < wide.width)
        val singleNarrow = PaddlePreprocessor.recTensor(
            pixels, srcWidth, srcHeight, narrow.left, narrow.top, narrow.right, narrow.bottom,
        )
        val singleWide = PaddlePreprocessor.recTensor(
            pixels, srcWidth, srcHeight, wide.left, wide.top, wide.right, wide.bottom,
        )
        val batch = PaddlePreprocessor.recBatchTensor(
            pixels, srcWidth, srcHeight, listOf(narrow, wide),
        )
        val h = PaddlePreprocessor.REC_HEIGHT
        assertEquals(wide.width, batch.width)
        assertEquals(2 * 3 * h * wide.width, batch.data.size)
        val plane = h * wide.width
        val sample = 3 * plane
        for (b in 0 until 2) {
            val single = if (b == 0) singleNarrow else singleWide
            val valid = single.width
            for (y in 0 until h) {
                for (x in 0 until wide.width) {
                    for (c in 0 until 3) {
                        val actual = batch.data[b * sample + c * plane + y * wide.width + x]
                        val expected = if (x < valid) {
                            single.data[c * h * valid + y * valid + x]
                        } else {
                            0f
                        }
                        assertEquals(expected, actual, 0f)
                    }
                }
            }
        }
    }

    @Test
    fun `ctc array decode honours offset for batched outputs`() {
        val dictionary = listOf("a", "b")
        val classes = 4
        val rows = arrayOf(
            floatArrayOf(0f, 1f, 0f, 0f),
            floatArrayOf(0f, 0f, 1f, 0f),
        )
        val data = FloatArray(5 + rows.size * classes + 3)
        rows.forEachIndexed { t, row ->
            row.copyInto(data, 5 + t * classes)
        }
        val result = PaddleOcrCtc.decode(data, 5, rows.size, classes, dictionary)
        assertEquals("ab", result.text)
        assertEquals(1f, result.confidence, 1e-5f)
    }

    @Test
    fun `ctc argmax decode matches probability decode`() {
        val dictionary = listOf("a", "b")
        val classes = 4
        val rows = arrayOf(
            floatArrayOf(1f, 0f, 0f, 0f), // blank
            floatArrayOf(0f, 0.8f, 0.1f, 0.1f), // a
            floatArrayOf(0f, 0.7f, 0.2f, 0.1f), // repeated a
            floatArrayOf(1f, 0f, 0f, 0f), // blank
            floatArrayOf(0f, 0f, 0.9f, 0.1f), // b
        )
        val data = FloatArray(rows.size * classes)
        rows.forEachIndexed { t, row -> row.copyInto(data, t * classes) }
        val expected = PaddleOcrCtc.decode(
            probabilities = FloatBuffer.wrap(data),
            timeSteps = rows.size,
            classes = classes,
            dictionary = dictionary,
        )
        val indices = LongArray(rows.size) { t ->
            var best = 0
            for (c in 1 until classes) {
                if (data[t * classes + c] > data[t * classes + best]) best = c
            }
            best.toLong()
        }
        val probs = FloatArray(rows.size) { t ->
            data[t * classes + indices[t].toInt()]
        }
        val actual = PaddleOcrCtc.decodeArgmax(indices, probs, 0, rows.size, dictionary)
        assertEquals(expected.text, actual.text)
        assertEquals(expected.confidence, actual.confidence, 1e-5f)
    }

    @Test
    fun `detector unclips valid boxes and drops weak components`() {
        val width = 12
        val height = 12
        val prob = FloatArray(width * height)
        for (y in 1..2) for (x in 1..2) prob[y * width + x] = 0.9f
        // Weak block: above pixel threshold but below box threshold.
        for (y in 8..9) for (x in 8..9) prob[y * width + x] = 0.3f

        val boxes = PaddleOcrDetector.detect(prob, width, height)
        assertEquals(1, boxes.size)
        val box = boxes.first()
        assertEquals(0.3f, box.left, 1e-4f)
        assertEquals(0.3f, box.top, 1e-4f)
        assertEquals(3.7f, box.right, 1e-4f)
        assertEquals(3.7f, box.bottom, 1e-4f)
        assertEquals(0.9f, box.score, 1e-4f)
    }

    @Test
    fun `detector joins diagonal pixels with 8 connectivity`() {
        val width = 3
        val height = 3
        val prob = FloatArray(width * height)
        prob[0] = 0.9f
        prob[1 * width + 1] = 0.9f
        prob[2 * width + 2] = 0.9f
        val boxes = PaddleOcrDetector.detect(prob, width, height)
        assertEquals(1, boxes.size)
        assertEquals(0f, boxes.first().left, 1e-4f)
        assertEquals(3f, boxes.first().right, 1e-4f)
    }

    @Test
    fun `ctc collapses repeats keeps blanks boundary and space`() {
        val dictionary = listOf("a", "b")
        val classes = 4
        val rows = arrayOf(
            floatArrayOf(1f, 0f, 0f, 0f), // blank
            floatArrayOf(0f, 0.8f, 0.1f, 0.1f), // a
            floatArrayOf(0f, 0.7f, 0.2f, 0.1f), // repeated a
            floatArrayOf(1f, 0f, 0f, 0f), // blank
            floatArrayOf(0f, 0f, 0.9f, 0.1f), // b
            floatArrayOf(0f, 0f, 0.6f, 0.4f), // repeated b
            floatArrayOf(0f, 0f, 0f, 1f), // space
            floatArrayOf(0f, 0f, 0.95f, 0.05f), // b
        )
        val data = FloatArray(rows.size * classes)
        rows.forEachIndexed { t, row ->
            row.copyInto(data, t * classes)
        }
        val result = PaddleOcrCtc.decode(
            probabilities = FloatBuffer.wrap(data),
            timeSteps = rows.size,
            classes = classes,
            dictionary = dictionary,
        )
        assertEquals("ab b", result.text)
        assertEquals((0.8f + 0.9f + 1f + 0.95f) / 4f, result.confidence, 1e-4f)
    }

    @Test
    fun `ctc blank between identical characters emits both`() {
        val dictionary = listOf("a")
        val classes = 3
        val rows = arrayOf(
            floatArrayOf(0f, 1f, 0f),
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f),
        )
        val data = FloatArray(rows.size * classes)
        rows.forEachIndexed { t, row -> row.copyInto(data, t * classes) }
        val result = PaddleOcrCtc.decode(FloatBuffer.wrap(data), rows.size, classes, dictionary)
        assertEquals("aa", result.text)
        assertEquals(1f, result.confidence, 1e-5f)
    }

    @Test
    fun `dictionary parser handles BOM CRLF and trailing blanks`() {
        val parsed = parsePaddleDictionary("\uFEFF一\r\n二\r\n\r\n".toByteArray(Charsets.UTF_8))
        assertEquals(listOf("一", "二"), parsed)
    }

    @Test
    fun `dictionary parser rejects empty or blank interior lines`() {
        assertThrows(IllegalArgumentException::class.java) {
            parsePaddleDictionary(ByteArray(0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            parsePaddleDictionary("a\n\nb\n".toByteArray(Charsets.UTF_8))
        }
        assertTrue(parsePaddleDictionary("a\n".toByteArray(Charsets.UTF_8)).isNotEmpty())
    }
}
