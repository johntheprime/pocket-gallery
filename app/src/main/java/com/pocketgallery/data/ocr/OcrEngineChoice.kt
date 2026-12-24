package com.pocketgallery.data.ocr

import android.content.Context

/** User-selectable OCR engines. */
enum class OcrEngineChoice(val key: String) {
    /** Bundled PaddleOCR PP-OCRv5 mobile on ONNX Runtime; works on all phones, slower. */
    PADDLE("paddle"),

    /** Bundled ML Kit Chinese model; the default engine (faster). */
    MLKIT("mlkit"),

    /** Rooted MIUI ContentExtension Paddle OCR; only offered on MIUI devices. */
    MIUI("miui"),
    ;

    companion object {
        fun fromKey(key: String?): OcrEngineChoice? =
            entries.firstOrNull { it.key == key }
    }
}

/** Engine availability, resolution and construction shared by scans and manual OCR. */
object OcrEngines {

    /** Engines this device can offer. MIUI is hidden outside MIUI systems. */
    @Suppress("UNUSED_PARAMETER")
    fun available(context: Context): List<OcrEngineChoice> =
        buildList {
            add(OcrEngineChoice.MLKIT)
            add(OcrEngineChoice.PADDLE)
            if (MiuiSystemOcrEngine.isAvailable()) add(OcrEngineChoice.MIUI)
        }

    /** Never run the MIUI engine on a device that does not support it. */
    @Suppress("UNUSED_PARAMETER")
    fun resolve(context: Context, requested: OcrEngineChoice?): OcrEngineChoice {
        val choice = requested ?: OcrEngineChoice.MLKIT
        return if (choice == OcrEngineChoice.MIUI && !MiuiSystemOcrEngine.isAvailable()) {
            OcrEngineChoice.MLKIT
        } else {
            choice
        }
    }

    fun create(context: Context, requested: OcrEngineChoice?): OcrEngine {
        val appContext = context.applicationContext
        return when (resolve(appContext, requested)) {
            OcrEngineChoice.PADDLE -> PaddleOcrEngine(appContext)
            OcrEngineChoice.MLKIT -> MlKitOcrEngine(appContext)
            OcrEngineChoice.MIUI -> MiuiSystemOcrEngine(appContext)
        }
    }
}
