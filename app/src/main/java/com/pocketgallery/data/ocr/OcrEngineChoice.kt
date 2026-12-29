package com.pocketgallery.data.ocr

import android.content.Context

/** User-selectable OCR engines. */
enum class OcrEngineChoice(val key: String) {
    /** Bundled PaddleOCR PP-OCRv6 tiny on ONNX Runtime; the default engine. */
    PADDLE("paddle"),

    /** Bundled ML Kit Chinese model; the faster legacy alternative. */
    MLKIT("mlkit"),

    /** Rooted MIUI ContentExtension Paddle OCR; only offered on MIUI devices. */
    MIUI("miui"),
    ;

    companion object {
        /** Default engine for automatic scans, manual OCR and reset-to-defaults. */
        val DEFAULT: OcrEngineChoice = PADDLE

        fun fromKey(key: String?): OcrEngineChoice? =
            entries.firstOrNull { it.key == key }

        /**
         * Resolve stored preferences: an explicit choice wins, the legacy
         * `use_system_ocr` boolean migrates to MIUI, otherwise the default.
         */
        fun fromPreferences(explicitKey: String?, legacySystemOcr: Boolean): OcrEngineChoice =
            fromKey(explicitKey)
                ?: if (legacySystemOcr) MIUI else DEFAULT
    }
}

/** Engine availability, resolution and construction shared by scans and manual OCR. */
object OcrEngines {

    /** Engines this device can offer. MIUI is hidden outside MIUI systems. */
    @Suppress("UNUSED_PARAMETER")
    fun available(context: Context): List<OcrEngineChoice> =
        available(MiuiSystemOcrEngine.isAvailable())

    internal fun available(miuiAvailable: Boolean): List<OcrEngineChoice> =
        buildList {
            add(OcrEngineChoice.DEFAULT)
            add(OcrEngineChoice.MLKIT)
            if (miuiAvailable) add(OcrEngineChoice.MIUI)
        }

    /** Never run the MIUI engine on a device that does not support it. */
    @Suppress("UNUSED_PARAMETER")
    fun resolve(context: Context, requested: OcrEngineChoice?): OcrEngineChoice =
        resolve(MiuiSystemOcrEngine.isAvailable(), requested)

    internal fun resolve(miuiAvailable: Boolean, requested: OcrEngineChoice?): OcrEngineChoice {
        val choice = requested ?: OcrEngineChoice.DEFAULT
        return if (choice == OcrEngineChoice.MIUI && !miuiAvailable) {
            OcrEngineChoice.DEFAULT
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
