package com.pocketgallery.data.media

/**
 * MediaStore write-consent chunk sizing.
 *
 * Two platform behaviours break a naive single `createWriteRequest` or a
 * pre-built list of PendingIntents:
 * 1. MediaProvider packs every URI into one ClipData carried inside the
 *    PermissionActivity intent. Thousands of URIs overflow the ~1 MB Binder
 *    transaction when the intent sender is launched, which AndroidX surfaces
 *    as RESULT_CANCELED ("edit permission not granted").
 * 2. MediaProvider builds every write-request PendingIntent with the fixed
 *    requestCode 42, the same target intent and FLAG_CANCEL_CURRENT. Calling
 *    `createWriteRequest` for chunk 2 therefore CANCELS chunk 1's unsent
 *    PendingIntent. Only ever create and launch ONE chunk's PendingIntent at
 *    a time (never pre-build them all).
 *
 * 1000 URIs keeps each ClipData well below the Binder budget and also stays
 * under the 2000-URI cap Android 16 enforces for apps targeting Baklava+.
 */
object WriteRequests {
    const val MAX_URIS_PER_REQUEST = 1000

    /**
     * Photos probed with a real `rw` open before a batch write decides between
     * writing directly, offering the one-time MANAGE_MEDIA grant, or chunked
     * system consent. 50 binder calls are fast even for a 27k-photo batch.
     */
    const val WRITE_PROBE_SAMPLE = 50

    fun <T> chunks(items: List<T>, size: Int = MAX_URIS_PER_REQUEST): List<List<T>> {
        require(size > 0) { "Chunk size must be positive" }
        return if (items.isEmpty()) emptyList() else items.chunked(size)
    }
}
