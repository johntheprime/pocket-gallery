package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrLineResult
import com.pocketgallery.data.ocr.OcrBox
import com.pocketgallery.data.ocr.OcrPreview
import com.pocketgallery.ui.detail.OcrCompareController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OcrCompareControllerTest {

    private fun photo(id: Long = 7) = PhotoEntity(
        id = id,
        bucketId = "b",
        bucketName = "B",
        relativePath = "Pictures/",
        displayName = "p.jpg",
        mime = "image/jpeg",
        isVideo = false,
        width = 1000,
        height = 800,
        sizeBytes = 100,
        dateTakenMs = 1L,
        dateModifiedMs = 1L,
    )

    private fun preview(choice: OcrEngineChoice, text: String) = OcrPreview(
        choice = choice,
        engineVersion = "${choice.key}/filter-1",
        kept = listOf(
            OcrLineResult(text, "zh", 0.9f, OcrBox(0, 0, 10, 10), 0),
        ),
        rawCount = 1,
        durationMs = 120L,
    )

    @Test
    fun `switching back to a cached engine does not re-run recognition`() = runTest {
        val runs = mutableListOf<OcrEngineChoice>()
        val controller = OcrCompareController(
            scope = this,
            runner = { _, choice ->
                runs.add(choice)
                preview(choice, choice.name)
            },
            applier = { _, _ -> OcrStatus.DONE },
        )
        val p = photo()
        controller.open(p)
        controller.select(p, OcrEngineChoice.MLKIT)
        advanceUntilIdle()
        controller.select(p, OcrEngineChoice.PADDLE)
        advanceUntilIdle()
        controller.select(p, OcrEngineChoice.MLKIT)
        advanceUntilIdle()

        assertEquals(
            listOf(OcrEngineChoice.MLKIT, OcrEngineChoice.PADDLE),
            runs,
        )
        assertEquals(OcrEngineChoice.MLKIT, controller.state.value.selected)
        assertEquals(2, controller.state.value.previews.size)
    }

    @Test
    fun `cancelRun stops an in-flight preview without caching it`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val controller = OcrCompareController(
            scope = this,
            runner = { _, choice ->
                gate.await()
                preview(choice, "text")
            },
            applier = { _, _ -> OcrStatus.DONE },
        )
        val p = photo()
        controller.open(p)
        controller.select(p, OcrEngineChoice.PADDLE)
        runCurrent()
        assertEquals(OcrEngineChoice.PADDLE, controller.state.value.running)

        controller.cancelRun()
        advanceUntilIdle()
        assertNull(controller.state.value.running)
        assertTrue(controller.state.value.previews.isEmpty())
    }

    @Test
    fun `applySelected persists chosen preview and closes sheet`() = runTest {
        var applied: OcrPreview? = null
        val controller = OcrCompareController(
            scope = this,
            runner = { _, choice -> preview(choice, "candidate text") },
            applier = { _, p ->
                applied = p
                OcrStatus.DONE
            },
        )
        val p = photo()
        controller.open(p)
        controller.select(p, OcrEngineChoice.MLKIT)
        advanceUntilIdle()

        var callbackStatus: OcrStatus? = null
        val job = launch { controller.applySelected(p) { callbackStatus = it } }
        advanceUntilIdle()

        assertEquals("candidate text", applied?.lines?.firstOrNull())
        assertEquals(OcrStatus.DONE, callbackStatus)
        assertFalse(controller.state.value.open)
        assertTrue(controller.state.value.applyDone)
        assertFalse(controller.state.value.applying)
        job.cancel()
    }

    @Test
    fun `null preview from runner marks timeout and keeps sheet open`() = runTest {
        val controller = OcrCompareController(
            scope = this,
            runner = { _, _ -> null },
            applier = { _, _ -> OcrStatus.DONE },
        )
        val p = photo()
        controller.open(p)
        controller.select(p, OcrEngineChoice.PADDLE)
        advanceUntilIdle()

        assertTrue(controller.state.value.open)
        assertTrue(controller.state.value.timedOut)
        assertEquals(OcrEngineChoice.PADDLE, controller.state.value.failed)
        assertNull(controller.state.value.running)
    }
}
