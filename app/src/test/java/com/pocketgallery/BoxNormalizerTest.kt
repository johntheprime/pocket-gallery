package com.pocketgallery

import androidx.exifinterface.media.ExifInterface
import com.pocketgallery.data.ocr.BoxNormalizer
import com.pocketgallery.data.ocr.OcrBox
import org.junit.Assert.assertEquals
import org.junit.Test

class BoxNormalizerTest {

    @Test
    fun `unrotated box normalizes proportionally`() {
        val nb = BoxNormalizer.normalize(
            OcrBox(100, 200, 300, 400),
            displayedWidth = 1000,
            displayedHeight = 800,
            orientation = 0,
        )
        assertEquals(1000, nb.left)
        assertEquals(2500, nb.top)
        assertEquals(3000, nb.right)
        assertEquals(5000, nb.bottom)
    }

    @Test
    fun `rotated box round-trips to the same displayed space`() {
        val orientations = listOf(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_ROTATE_180,
            ExifInterface.ORIENTATION_UNDEFINED,
        )
        val box = OcrBox(120, 340, 880, 640)
        for (orientation in orientations) {
            val normalized = BoxNormalizer.normalize(box, 1000, 1000, orientation)
            val displayed = BoxNormalizer.toDisplayedSpace(normalized, orientation)
            // Compare fractions; rounding to 0..10000 allows small drift.
            assertEquals(box.left / 1000f, displayed.left / 10000f, 0.002f)
            assertEquals(box.top / 1000f, displayed.top / 10000f, 0.002f)
            assertEquals(box.right / 1000f, displayed.right / 10000f, 0.002f)
            assertEquals(box.bottom / 1000f, displayed.bottom / 10000f, 0.002f)
        }
    }

    @Test
    fun `out of range boxes clamp`() {
        val nb = BoxNormalizer.normalize(
            OcrBox(-50, 900, 1200, 1100),
            1000,
            1000,
            0,
        )
        assertEquals(0, nb.left)
        assertEquals(BoxNormalizer.SCALE, nb.right)
        assertEquals(BoxNormalizer.SCALE, nb.bottom)
    }

    @Test
    fun `displayed size swaps axes for quarter turns`() {
        val swapped = listOf(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
        )
        for (orientation in swapped) {
            assertEquals(
                800 to 1200,
                BoxNormalizer.displayedSize(1200, 800, orientation),
            )
        }
        val unchanged = listOf(
            ExifInterface.ORIENTATION_UNDEFINED,
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface.ORIENTATION_ROTATE_180,
        )
        for (orientation in unchanged) {
            assertEquals(
                1200 to 800,
                BoxNormalizer.displayedSize(1200, 800, orientation),
            )
        }
    }
}
