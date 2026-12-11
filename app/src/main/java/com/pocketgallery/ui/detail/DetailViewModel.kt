package com.pocketgallery.ui.detail

import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.GalleryRepository
import com.pocketgallery.data.GalleryRepository.ArchiveResult
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.ocr.OcrHighlight
import com.pocketgallery.data.settings.ViewerAction
import com.pocketgallery.ui.common.ArchiveFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Detail viewer over a fixed id list (the grid/album order at open time).
 * Phase 3 adds the OCR "text tab" on top of this.
 */
class DetailViewModel(
    app: Application,
    private val photoIds: List<Long>,
    startIndex: Int,
    private val highlightQuery: String? = null,
    private val filterArchived: Boolean = false,
) : AndroidViewModel(app) {

    data class UiState(
        val photos: List<PhotoEntity> = emptyList(),
        val index: Int = 0,
        val message: Int? = null,
        val messageArgs: List<Any> = emptyList(),
        val token: Int = 0,
    )

    private val session = DetailSession(photoIds, startIndex)
    private val photos = MutableStateFlow<List<PhotoEntity>>(emptyList())
    private val index = MutableStateFlow(session.currentIndex)
    private val message = MutableStateFlow<Pair<Int, List<Any>>?>(null)
    private val token = MutableStateFlow(0)

    private val stateFlow: StateFlow<UiState> = combine(
        photos, index,
        combine(message, token) { m, t -> m to t },
    ) { list, idx, msg ->
        UiState(
            photos = list,
            index = idx,
            message = msg.first?.first,
            messageArgs = msg.first?.second ?: emptyList(),
            token = msg.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    val state: StateFlow<UiState> get() = stateFlow

    /** User-configured order of the bottom bar buttons. */
    val viewerActionOrder: StateFlow<List<ViewerAction>> =
        Container.settings.viewerActionOrder.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ViewerAction.DEFAULT_ORDER,
        )

    /** Grid density for the grouped similar-results screen. */
    val gridColumns: StateFlow<Int> =
        Container.settings.gridColumns.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            com.pocketgallery.data.settings.GridDensity.LEVELS.first(),
        )

    /** OCR lines of the currently viewed photo (phase 3 text tab). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val lines: StateFlow<List<OcrLineEntity>> = combine(photos, index) { list, idx ->
        list.getOrNull(idx)?.id
    }.flatMapLatest { photoId ->
        if (photoId == null) {
            flowOf(emptyList())
        } else {
            Container.db.ocrLineDao().observeByPhoto(photoId)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Selected line for the tap-to-highlight overlay, or null. */
    private val selectedLine = MutableStateFlow<Int?>(null)
    val selectedLineIndex: StateFlow<Int?> get() = selectedLine

    /**
     * True while browsing the full gallery around a search hit (the viewer's
     * "adjacent photos" link). Back returns to the search result list.
     */
    private val neighbors = MutableStateFlow(false)
    val neighborsMode: StateFlow<Boolean> get() = neighbors

    /** True while browsing CLIP-similar photos for the current image. */
    private val similar = MutableStateFlow(false)
    val similarMode: StateFlow<Boolean> get() = similar

    private val similarScoresState = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val similarScores: StateFlow<Map<Long, Float>> get() = similarScoresState

    private val similarThresholdState = MutableStateFlow(com.pocketgallery.data.GalleryRepository.SIMILAR_MIN_SCORE)
    val similarThreshold: StateFlow<Float> get() = similarThresholdState
    private var similarJob: kotlinx.coroutines.Job? = null

    /** Every match down to the exploration floor; the grid groups these. */
    private val similarRowsState = MutableStateFlow<List<com.pocketgallery.data.GalleryRepository.SimilarPhoto>>(emptyList())
    val similarResults: StateFlow<List<com.pocketgallery.data.GalleryRepository.SimilarPhoto>> get() = similarRowsState

    /**
     * The grouped grid is shown while [similar] is true and the pager is closed.
     * Tapping a grid cell opens the pager; back from the pager returns here.
     */
    private val similarGridState = MutableStateFlow(false)
    val similarGrid: StateFlow<Boolean> get() = similarGridState

    /**
     * One-shot pager jump request. Both the initial start page and the
     * search ↔ neighbours list swap use it. The fields are named so callers
     * cannot mix up the sequence number with the target page (a plain Pair
     * destructured the wrong way made every tap land on page 1).
     */
    data class PagerJump(val seq: Int, val page: Int)

    private val jump = MutableStateFlow(PagerJump(1, session.startIndex))
    val jumpRequest: StateFlow<PagerJump> get() = jump
    private var jumpSeq = 1

    private var originalPhotos: List<PhotoEntity> = emptyList()
    private var originalIndex: Int = session.startIndex

    /**
     * Line indices matched by the search query this viewer was opened from
     * (search-result reverse lookup); empty outside search.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val matchedLines: StateFlow<Set<Int>> = lines.map { list ->
        OcrHighlight.matchedPositions(list.map { it.text }, highlightQuery)
            .mapNotNull { list.getOrNull(it)?.lineIndex }
            .toSet()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Non-null → the UI launches the MediaStore write-consent dialog. */
    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> get() = pendingWrite

    /** Archive/unarchive waiting for the write-consent result. */
    private var pendingArchive: Pair<Long, Boolean>? = null

    /** In-place writes share one consent launcher: know which job to resume. */
    private enum class PendingWriteOp { COMPRESS, RESTORE }
    private var pendingWriteOp = PendingWriteOp.COMPRESS

    /** Original copy id → compressed photo id, waiting for write consent. */
    private var pendingRestore: Pair<Long, Long>? = null

    /** True while the current photo is being compressed in place. */
    private val compressState = MutableStateFlow(false)
    val compressing: StateFlow<Boolean> get() = compressState

    init {
        viewModelScope.launch {
            val loaded = Container.repository.photos(photoIds)
            photos.value = loaded
            index.value = session.startIndex.coerceIn(0, (loaded.size - 1).coerceAtLeast(0))
        }
        viewModelScope.launch {
            similarThresholdState.value = Container.repository.settings.similarMinScorePercent.first() / 100f
        }
    }

    fun setIndex(i: Int) {
        session.select(i)
        index.value = i
        selectedLine.value = null
    }

    /**
     * Search-result viewer → browse the full gallery around the current hit.
     * The list swap keeps the same photo; [exitNeighbors] returns to the
     * search hit that was on screen when the link was tapped.
     */
    fun enterNeighbors() {
        if (neighbors.value) return
        viewModelScope.launch {
            // Read the current photo inside the coroutine: swiping while the
            // gallery list loads must link from where the user actually is.
            val current = photos.value.getOrNull(index.value) ?: return@launch
            val all = Container.repository.observeGallery().first()
            val target = all.indexOfFirst { it.id == current.id }
            if (target < 0) return@launch
            originalPhotos = photos.value
            originalIndex = index.value
            similar.value = false
            neighbors.value = true
            photos.value = all
            index.value = target
            selectedLine.value = null
            jumpSeq += 1
            jump.value = PagerJump(jumpSeq, target)
        }
    }

    /** Leave neighbour/similar browsing and restore the original list. */
    fun exitNeighbors() {
        if (!neighbors.value && !similar.value) return
        neighbors.value = false
        similar.value = false
        similarGridState.value = false
        similarRowsState.value = emptyList()
        similarScoresState.value = emptyMap()
        val back = originalIndex.coerceIn(0, (originalPhotos.size - 1).coerceAtLeast(0))
        photos.value = originalPhotos
        index.value = back
        selectedLine.value = null
        jumpSeq += 1
        jump.value = PagerJump(jumpSeq, back)
    }

    /**
     * Find semantically similar photos (CLIP embedding) and show them as a
     * confidence-grouped grid. Results are collected down to
     * [GalleryRepository.SIMILAR_EXPLORE_FLOOR] so the grid can fold the bands
     * below the user's default threshold instead of hiding them; the pager's
     * slider still filters from there.
     */
    fun findSimilar() {
        if (similar.value) return
        val current = photos.value.getOrNull(index.value) ?: return
        viewModelScope.launch {
            val results = Container.repository.similarPhotos(
                current.id,
                limit = GalleryRepository.SIMILAR_EXPLORE_LIMIT,
                minScore = GalleryRepository.SIMILAR_EXPLORE_FLOOR,
                relativeMin = 0f,
            )
            if (results.isEmpty()) {
                message.value = R.string.detail_no_similar to emptyList()
                token.value += 1
                return@launch
            }
            originalPhotos = photos.value
            originalIndex = index.value
            neighbors.value = false
            similar.value = true
            similarGridState.value = true
            similarRowsState.value = results
            similarScoresState.value = results.associate { it.photo.id to it.score }
            selectedLine.value = null
        }
    }

    /** Pager -> grouped grid (the grid is the results home for this source). */
    fun showSimilarGrid() {
        if (similar.value) similarGridState.value = true
    }

    /** Open one grouped result in the pager, keeping the score list for labels. */
    fun openSimilarResult(photoId: Long) {
        val rows = similarRowsState.value
        val target = rows.indexOfFirst { it.photo.id == photoId }
        if (target < 0) return
        similarGridState.value = false
        photos.value = rows.map { it.photo }
        index.value = target
        selectedLine.value = null
        jumpSeq += 1
        jump.value = PagerJump(jumpSeq, target)
    }

    fun updateSimilarThreshold(minScore: Float) {
        val clamped = minScore.coerceIn(0.50f, 0.99f)
        similarThresholdState.value = clamped
        if (!similar.value) return
        // On the grouped grid the threshold only controls which bands are
        // folded; it is applied next time a result is opened.
        if (similarGridState.value) return
        val source = originalPhotos.getOrNull(originalIndex) ?: photos.value.getOrNull(index.value) ?: return
        similarJob?.cancel()
        similarJob = viewModelScope.launch {
            // Same exploration window as the grouped grid: the slider is a pure
            // floor, so 50% really means 50% instead of being cut by the
            // old relative-to-best filter.
            val results = Container.repository.similarPhotos(
                source.id,
                limit = GalleryRepository.SIMILAR_EXPLORE_LIMIT,
                minScore = clamped,
                relativeMin = 0f,
            )
            if (results.isEmpty()) {
                similarScoresState.value = emptyMap()
                photos.value = emptyList()
                index.value = 0
                message.value = R.string.detail_no_similar to emptyList()
                token.value += 1
                return@launch
            }
            similarScoresState.value = results.associate { it.photo.id to it.score }
            photos.value = results.map { it.photo }
            val safe = index.value.coerceIn(0, results.lastIndex)
            index.value = safe
            selectedLine.value = null
            jumpSeq += 1
            jump.value = PagerJump(jumpSeq, safe)
        }
    }

    fun toggleSelectedLine(lineIndex: Int) {
        selectedLine.value = if (selectedLine.value == lineIndex) null else lineIndex
    }

    /** Manual per-photo OCR from the detail view (phase 3). */
    fun ocrCurrent() {
        val current = photos.value.getOrNull(index.value) ?: return
        viewModelScope.launch {
            try {
                Container.ocrPipeline.recognizePhoto(current.id)
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    /**
     * Compress the photo currently on screen in place (round 10). Uses the
     * global target and keeps the original in the originals album, mirroring
     * the batch default.
     *
     * Always ask for the batch write consent first, exactly like the gallery
     * selection path: a successful `rw` probe does not prove that MediaStore
     * will accept the in-place overwrite or the follow-up re-scan that restores
     * DATE_TAKEN. With MANAGE_MEDIA + ACCESS_MEDIA_LOCATION the request is
     * silent. [onWriteResult] continues the job. If the request itself fails
     * but the photo is really writable, fall back to the direct path.
     */
    fun compressCurrent() {
        val current = photos.value.getOrNull(index.value) ?: return
        if (current.isVideo) {
            message.value = R.string.detail_readonly_video to emptyList()
            token.value += 1
            return
        }
        if (compressState.value) return
        pendingWriteOp = PendingWriteOp.COMPRESS
        pendingRestore = null
        viewModelScope.launch {
            try {
                pendingWrite.value = Container.repository.prepareWrite(listOf(current.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (Container.compressor.canWrite(current)) {
                    doCompress(current)
                } else {
                    message.value = R.string.selection_write_failed to listOf(e.message ?: "?")
                    token.value += 1
                }
            }
        }
    }

    /** Result of the system write-consent dialog (detail compression / archive). */
    fun onWriteResult(granted: Boolean) {
        pendingWrite.value = null
        val archive = pendingArchive
        pendingArchive = null
        if (archive != null) {
            if (granted) {
                applyArchived(archive.first, archive.second)
            } else {
                message.value = R.string.archive_write_denied to emptyList()
                token.value += 1
            }
            return
        }
        if (!granted) {
            pendingRestore = null
            pendingWriteOp = PendingWriteOp.COMPRESS
            message.value = R.string.selection_write_denied to emptyList()
            token.value += 1
            return
        }
        val restore = pendingRestore
        val op = pendingWriteOp
        pendingRestore = null
        pendingWriteOp = PendingWriteOp.COMPRESS
        if (op == PendingWriteOp.RESTORE && restore != null) {
            doRestore(restore.first, restore.second)
            return
        }
        val current = photos.value.getOrNull(index.value) ?: return
        doCompress(current)
    }

    private fun doCompress(photo: PhotoEntity) {
        if (compressState.value) return
        compressState.value = true
        viewModelScope.launch {
            try {
                val targetKb = Container.settings.compression.first().targetKb
                // Decode/encode is heavy; never run it on the main thread.
                withContext(Dispatchers.Default) {
                    Container.compressor.compress(photo, targetKb, retainOriginal = true)
                }
                // Refresh the row so the info panel and grid reflect the new
                // size/compressed flag without leaving the viewer.
                Container.repository.photo(photo.id)?.let { refreshed ->
                    photos.value = photos.value.map {
                        if (it.id == refreshed.id) refreshed else it
                    }
                }
                message.value = R.string.detail_compress_done to emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                compressState.value = false
                token.value += 1
            }
        }
    }

    /**
     * Restore a kept original over its compressed photo. Both ids are supplied
     * by the viewer: it may be showing the original (backup → target) or the
     * compressed photo (target → backup). Restoring still rewrites the target
     * in place, so it uses the same write-consent flow as compression.
     */
    fun restoreOriginal(backupId: Long, targetId: Long) {
        if (compressState.value) return
        pendingWriteOp = PendingWriteOp.RESTORE
        pendingRestore = backupId to targetId
        viewModelScope.launch {
            val target = Container.repository.photo(targetId)
            if (target == null) {
                pendingRestore = null
                pendingWriteOp = PendingWriteOp.COMPRESS
                return@launch
            }
            try {
                pendingWrite.value = Container.repository.prepareWrite(listOf(targetId))
            } catch (e: CancellationException) {
                pendingRestore = null
                pendingWriteOp = PendingWriteOp.COMPRESS
                throw e
            } catch (e: Exception) {
                pendingRestore = null
                pendingWriteOp = PendingWriteOp.COMPRESS
                if (Container.compressor.canWrite(target)) {
                    doRestore(backupId, targetId)
                } else {
                    message.value = R.string.selection_write_failed to listOf(e.message ?: "?")
                    token.value += 1
                }
            }
        }
    }

    private fun doRestore(backupId: Long, targetId: Long) {
        if (compressState.value) return
        compressState.value = true
        viewModelScope.launch {
            try {
                val viewedBackup = photos.value.any { it.id == backupId }
                val ok = withContext(Dispatchers.IO) {
                    Container.originals.restore(backupId, targetId)
                }
                if (!ok) {
                    message.value = R.string.detail_restore_failed to emptyList()
                    token.value += 1
                    return@launch
                }
                val refreshed = Container.repository.photo(targetId)
                photos.value = photos.value.mapNotNull { photo ->
                    when {
                        photo.id == targetId -> refreshed ?: photo
                        photo.id == backupId -> null
                        else -> photo
                    }
                }
                if (viewedBackup && refreshed != null) {
                    val targetIndex = photos.value.indexOfFirst { it.id == targetId }
                    if (targetIndex >= 0) {
                        session.select(targetIndex)
                        index.value = targetIndex
                        jumpSeq += 1
                        jump.value = PagerJump(jumpSeq, targetIndex)
                    }
                }
                val safeIndex = index.value.coerceIn(0, (photos.value.size - 1).coerceAtLeast(0))
                if (safeIndex != index.value) {
                    session.select(safeIndex)
                    index.value = safeIndex
                }
                message.value = R.string.detail_restore_done to emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                compressState.value = false
                token.value += 1
            }
        }
    }

    /** Discard only the app-created original; the compressed photo is untouched. */
    fun discardOriginal(backupId: Long) {
        val targetId = photos.value.firstNotNullOfOrNull { photo ->
            when {
                photo.id == backupId -> photo.backupOfPhotoId
                photo.originalBackupId == backupId -> photo.id
                else -> null
            }
        }
        viewModelScope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    Container.originals.discard(backupId)
                }
                if (!ok) {
                    message.value = R.string.detail_discard_failed to emptyList()
                    token.value += 1
                    return@launch
                }
                val refreshed = targetId?.let { Container.repository.photo(it) }
                photos.value = photos.value.mapNotNull { photo ->
                    when {
                        photo.id == backupId -> null
                        targetId != null && photo.id == targetId -> refreshed ?: photo
                        else -> photo
                    }
                }
                val safeIndex = index.value.coerceIn(0, (photos.value.size - 1).coerceAtLeast(0))
                if (safeIndex != index.value) {
                    session.select(safeIndex)
                    index.value = safeIndex
                }
                message.value = R.string.detail_discard_done to emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                token.value += 1
            }
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    fun setArchived(photoId: Long, archived: Boolean) {
        pendingWrite.value = null
        pendingArchive = photoId to archived
        viewModelScope.launch {
            try {
                pendingWrite.value = Container.repository.prepareWrite(listOf(photoId))
            } catch (e: CancellationException) {
                pendingArchive = null
                throw e
            } catch (e: Exception) {
                // Consent may already be held; fall back to a direct move.
                pendingArchive = null
                applyArchived(photoId, archived)
            }
        }
    }

    private fun applyArchived(photoId: Long, archived: Boolean) {
        viewModelScope.launch {
            val result = try {
                Container.repository.setArchived(listOf(photoId), archived)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ArchiveResult()
            }
            val (res, args) = if (result.updated == 0) {
                ArchiveFeedback.failure(getApplication(), archived)
            } else {
                ArchiveFeedback.message(getApplication(), archived, result)
            }
            message.value = res to args
            token.value += 1
            // The viewer shows only the active filter's contents, so a
            // successful flag change removes the photo from the local list
            // only when its new flag no longer matches the filter the viewer
            // was opened under. Search/album viewers keep the photo because
            // their list is not defined by the archive flag.
            if (result.updated > 0 && archived != filterArchived) {
                photos.value = photos.value.filterNot { it.id == photoId }
            }
        }
    }

    private fun fail(e: Exception) {
        message.value = R.string.sync_failed to listOf(e.message ?: "?")
        token.value += 1
    }
}
