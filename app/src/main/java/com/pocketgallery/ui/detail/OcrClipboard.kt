package com.pocketgallery.ui.detail

/** Clipboard payloads for the OCR text tab. */
object OcrClipboard {

    fun oneLine(text: String): String = text

    /** Whole-text copy with smart continuation joining and meaningful breaks. */
    fun allLines(lines: List<String>): String = OcrSmartJoin.joinLines(lines)
}
