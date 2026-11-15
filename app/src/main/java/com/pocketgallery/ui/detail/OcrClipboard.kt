package com.pocketgallery.ui.detail

/** Clipboard payloads for the OCR text tab. */
object OcrClipboard {

    fun oneLine(text: String): String = text

    fun allLines(lines: List<String>): String = lines.joinToString("\n")
}
