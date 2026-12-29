package com.pocketgallery

import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrEngines
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrEngineDefaultsTest {

    @Test
    fun `paddleocr is the default engine`() {
        assertEquals(OcrEngineChoice.PADDLE, OcrEngineChoice.DEFAULT)
        assertEquals(OcrEngineChoice.PADDLE, OcrEngineChoice.fromPreferences(null, false))
        assertEquals(OcrEngineChoice.PADDLE, OcrEngineChoice.fromPreferences("unknown", false))
        assertEquals(OcrEngineChoice.PADDLE, OcrEngines.resolve(miuiAvailable = false, requested = null))
        assertEquals(OcrEngineChoice.PADDLE, OcrEngines.resolve(miuiAvailable = true, requested = null))
    }

    @Test
    fun `explicit engine choice wins over default`() {
        assertEquals(OcrEngineChoice.MLKIT, OcrEngineChoice.fromPreferences("mlkit", false))
        assertEquals(OcrEngineChoice.MLKIT, OcrEngineChoice.fromPreferences("mlkit", true))
        assertEquals(
            OcrEngineChoice.MLKIT,
            OcrEngines.resolve(miuiAvailable = true, requested = OcrEngineChoice.MLKIT),
        )
    }

    @Test
    fun `legacy system ocr migrates to miui only when available`() {
        assertEquals(OcrEngineChoice.MIUI, OcrEngineChoice.fromPreferences(null, true))
        assertEquals(
            OcrEngineChoice.MIUI,
            OcrEngines.resolve(miuiAvailable = true, requested = OcrEngineChoice.MIUI),
        )
        assertEquals(
            OcrEngineChoice.PADDLE,
            OcrEngines.resolve(miuiAvailable = false, requested = OcrEngineChoice.MIUI),
        )
    }

    @Test
    fun `engine chooser lists paddleocr first with miui only when available`() {
        assertEquals(
            listOf(OcrEngineChoice.PADDLE, OcrEngineChoice.MLKIT),
            OcrEngines.available(miuiAvailable = false),
        )
        assertEquals(
            listOf(OcrEngineChoice.PADDLE, OcrEngineChoice.MLKIT, OcrEngineChoice.MIUI),
            OcrEngines.available(miuiAvailable = true),
        )
    }
}
