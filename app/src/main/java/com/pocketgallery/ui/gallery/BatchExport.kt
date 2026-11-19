package com.pocketgallery.ui.gallery

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.pocketgallery.data.db.entity.PhotoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Copies the selected media into a folder chosen with the system
 * `ACTION_OPEN_DOCUMENT_TREE` picker. Everything stays on device: originals
 * are only read, new files are written through the Storage Access Framework.
 */
object BatchExport {

    data class Result(val ok: Int, val failed: Int)

    suspend fun export(
        context: Context,
        photos: List<PhotoEntity>,
        treeUri: Uri,
    ): Result = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var ok = 0
        var failed = 0
        for (photo in photos) {
            try {
                val destination = createDocument(resolver, treeUri, photo)
                resolver.openInputStream(photoUri(photo))?.use { input ->
                    resolver.openOutputStream(destination)?.use { output ->
                        input.copyTo(output)
                    } ?: error("Cannot open export destination for ${photo.displayName}")
                } ?: error("Cannot read ${photo.displayName}")
                ok++
            } catch (e: Exception) {
                Log.w("BatchExport", "export failed for ${photo.displayName}", e)
                failed++
            }
        }
        Result(ok = ok, failed = failed)
    }

    private fun createDocument(
        resolver: android.content.ContentResolver,
        treeUri: Uri,
        photo: PhotoEntity,
    ): Uri {
        val mime = photo.mime.ifBlank { if (photo.isVideo) "video/*" else "image/*" }
        val baseName = photo.displayName.ifBlank { "photo-${photo.id}" }
        // The picker returns a *tree* URI; createDocument needs the document
        // URI of that tree's root, not the tree URI itself.
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        var lastError: Exception? = null
        for (attempt in 0..50) {
            val name = BatchShare.numberedName(baseName, attempt)
            try {
                return DocumentsContract.createDocument(resolver, parent, mime, name)
                    ?: error("Export provider rejected $name")
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Cannot create ${photo.displayName}")
    }
}
