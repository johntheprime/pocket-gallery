package com.pocketgallery

import com.pocketgallery.data.detection.YoloPostprocess
import com.pocketgallery.data.detection.YoloPreprocess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YoloPostprocessTest {

    private val labels = listOf("cat", "dog")

    @Test
    fun `letterbox keeps aspect ratio and pads the short axis`() {
        val plan = YoloPreprocess.plan(srcWidth = 1280, srcHeight = 720, targetWidth = 640, targetHeight = 640)
        assertEquals(640, plan.scaledWidth)
        assertEquals(360, plan.scaledHeight)
        assertEquals(0, plan.padLeft)
        assertEquals(140, plan.padTop)
        assertEquals(0.5f, plan.scale, 1e-6f)

        val pixels = IntArray(plan.scaledWidth * plan.scaledHeight) { 0xFFFF0000.toInt() }
        val tensor = YoloPreprocess.toNchw(pixels, plan.scaledWidth, plan.scaledHeight, plan)
        assertEquals(3 * 640 * 640, tensor.size)
        // Top padding stays gray (114/255) on every channel.
        assertEquals(114f / 255f, tensor[0], 1e-4f)
        assertEquals(114f / 255f, tensor[640 * 640], 1e-4f)
        // First image pixel is red, NCHW order.
        val start = 140 * 640
        assertEquals(1f, tensor[start], 1e-4f)
        assertEquals(0f, tensor[640 * 640 + start], 1e-4f)
        assertEquals(0f, tensor[2 * 640 * 640 + start], 1e-4f)
    }

    @Test
    fun `decodes channel-major YOLOv8 output with class confidence`() {
        // dims (1, 4+2, 1 anchor): cx=320 cy=320 w=200 h=200, cat=0.2 dog=0.9
        val output = floatArrayOf(320f, 320f, 200f, 200f, 0.2f, 0.9f)
        val detections = YoloPostprocess.decode(
            output = output,
            dim1 = 6,
            dim2 = 1,
            labels = labels,
            sourceWidth = 640,
            sourceHeight = 640,
        )
        assertEquals(1, detections.size)
        val d = detections[0]
        assertEquals("dog", d.label)
        assertEquals(0.9f, d.confidence, 1e-5f)
        assertEquals(0.34375f, d.x1, 1e-4f)
        assertEquals(0.65625f, d.x2, 1e-4f)
    }

    @Test
    fun `decodes row-per-anchor YOLOv5 output using objectness`() {
        // dims (1, 1 anchor, 5+2): cx=320 cy=320 w=200 h=200, obj=0.5, cat=0.8, dog=0.9
        val output = floatArrayOf(320f, 320f, 200f, 200f, 0.5f, 0.8f, 0.9f)
        val detections = YoloPostprocess.decode(
            output = output,
            dim1 = 1,
            dim2 = 7,
            labels = labels,
            sourceWidth = 640,
            sourceHeight = 640,
            confidenceThreshold = 0.25f,
        )
        assertEquals(1, detections.size)
        assertEquals("dog", detections[0].label)
        assertEquals(0.45f, detections[0].confidence, 1e-5f)
    }

    @Test
    fun `maps boxes back through letterbox padding to normalized source coords`() {
        // Source 1280x720 -> scale 0.5, padTop 140. Box centered at (640, 360) source
        // corresponds to model (320, 320); size 200 source -> 100 model.
        val output = floatArrayOf(320f, 320f, 100f, 100f, 0f, 0.9f)
        val detections = YoloPostprocess.decode(
            output = output,
            dim1 = 6,
            dim2 = 1,
            labels = labels,
            sourceWidth = 1280,
            sourceHeight = 720,
        )
        assertEquals(1, detections.size)
        val d = detections[0]
        assertEquals(0.5f, (d.x1 + d.x2) / 2f, 1e-3f)
        assertEquals(0.5f, (d.y1 + d.y2) / 2f, 1e-3f)
        assertTrue(d.x2 - d.x1 > 0f && d.y2 - d.y1 > 0f)
    }

    @Test
    fun `suppresses overlapping same-class boxes and keeps the stronger one`() {
        // Channel-major (6 channels, 3 anchors): two overlapping cats + one dog elsewhere.
        val flat = floatArrayOf(
            320f, 325f, 100f, // cx
            320f, 320f, 100f, // cy
            200f, 200f, 100f, // w
            200f, 200f, 100f, // h
            0.9f, 0.8f, 0.1f, // cat
            0.1f, 0.2f, 0.95f, // dog
        )
        val detections = YoloPostprocess.decode(
            output = flat,
            dim1 = 6,
            dim2 = 3,
            labels = labels,
            sourceWidth = 640,
            sourceHeight = 640,
        )
        assertEquals(2, detections.size)
        assertEquals("dog", detections[0].label)
        assertEquals("cat", detections[1].label)
        assertEquals(0.9f, detections[1].confidence, 1e-5f)
    }

    @Test
    fun `mismatched shape returns no detections instead of crashing`() {
        val detections = YoloPostprocess.decode(
            output = FloatArray(10),
            dim1 = 5,
            dim2 = 2,
            labels = labels,
            sourceWidth = 640,
            sourceHeight = 640,
        )
        assertTrue(detections.isEmpty())
    }
}
