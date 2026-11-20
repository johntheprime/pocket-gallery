package com.pocketgallery.ui.detail

import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.ocr.OcrHighlight
import com.pocketgallery.ui.common.TrashPolicy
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
) : AndroidViewModel(app) {

    data class UiState(
        val photos: List<PhotoEntity> = emptyList(),
        val index: Int = 0,
        /** Non-null → launch this system trash confirm; cleared after launch. */
        val pendingTrash: PendingIntent? = null,
        val message: Int? = null,
        val messageArgs: List<Any> = emptyList(),
        val token: Int = 0,
    )

    private val session = DetailSession(photoIds, startIndex)
    private val photos = MutableStateFlow<List<PhotoEntity>>(emptyList())
    private val index = MutableStateFlow(session.currentIndex)
    private val pendingTrash = MutableStateFlow<PendingIntent?>(null)
    private val message = MutableStateFlow<Pair<Int, List<Any>>?>(null)
    private val token = MutableStateFlow(0)

    private val stateFlow: StateFlow<UiState> = combine(
        photos, index, pendingTrash,
        combine(message, token) { m, t -> m to t },
    ) { list, idx, trash, msg ->
        UiState(
            photos = list,
            index = idx,
            pendingTrash = trash,
            message = msg.first?.first,
            messageArgs = msg.first?.second ?: emptyList(),
            token = msg.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    val state: StateFlow<UiState> get() = stateFlow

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

    /** In-app confirm before the OS trash request (settings; default off). */
    val confirmTrash: StateFlow<Boolean> = Container.settings.confirmTrash
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrashPolicy.CONFIRM_BY_DEFAULT)

    /** Non-null → the UI launches the MediaStore write-consent dialog. */
    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> get() = pendingWrite

    /** True while the current photo is being compressed in place. */
    private val compressState = MutableStateFlow(false)
    val compressing: StateFlow<Boolean> get() = compressState

    init {
        viewModelScope.launch {
            val loaded = Container.repository.photos(photoIds)
            photos.value = loaded
            index.value = session.startIndex.coerceIn(0, (loaded.size - 1).coerceAtLeast(0))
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
            neighbors.value = true
            photos.value = all
            index.value = target
            selectedLine.value = null
            jumpSeq += 1
            jump.value = PagerJump(jumpSeq, target)
        }
    }

    /** Leave neighbour browsing and restore the search hit + list. */
    fun exitNeighbors() {
        if (!neighbors.value) return
        neighbors.value = false
        val back = originalIndex.coerceIn(0, (originalPhotos.size - 1).coerceAtLeast(0))
        photos.value = originalPhotos
        index.value = back
        selectedLine.value = null
        jumpSeq += 1
        jump.value = PagerJump(jumpSeq, back)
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
     * global target and keeps a backup, mirroring the batch action. Fast path
     * when MANAGE_MEDIA is available; otherwise the system write consent sheet
     * is launched and [onWriteResult] continues the job.
     */
    fun compressCurrent() {
        val current = photos.value.getOrNull(index.value) ?: return
        if (current.isVideo) {
            message.value = R.string.detail_readonly_video to emptyList()
            token.value += 1
            return
        }
        if (compressState.value) return
        viewModelScope.launch {
            val writable = Container.compressor.canWrite(current)
            if (writable) {
                doCompress(current)
                return@launch
            }
            try {
                pendingWrite.value = Container.repository.prepareWrite(listOf(current.id))
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    /** Result of the system write-consent dialog for detail compression. */
    fun onWriteResult(granted: Boolean) {
        pendingWrite.value = null
        if (!granted) {
            message.value = R.string.selection_write_denied to emptyList()
            token.value += 1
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
                    Container.compressor.compress(photo, targetKb, keepOriginal = true)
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

    fun consumeMessage() {
        message.value = null
    }

    fun requestDelete(photoId: Long) {
        viewModelScope.launch {
            try {
                pendingTrash.value = Container.repository.prepareTrash(listOf(photoId))
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun onTrashLaunched() {
        // Backwards-compatible alias used nowhere critical.
        onTrashResult(true)
    }

    /** Result of the OS trash sheet; cancel must not delete locally. */
    fun onTrashResult(osResultOk: Boolean) {
        pendingTrash.value = null
        if (!TrashPolicy.shouldRemoveLocalRow(osResultOk)) return
        message.value = R.string.trash_done to emptyList()
        token.value += 1
        // Remove the photo from the local list; rows disappear on resync.
        val current = photos.value
        if (index.value < current.size) {
            photos.value = current.filterNot { it.id == current[index.value].id }
            viewModelScope.launch {
                runCatching { Container.repository.syncMediaStore() }
            }
        }
    }

    fun setArchived(photoId: Long, archived: Boolean) {
        viewModelScope.launch {
            Container.repository.setArchived(listOf(photoId), archived)
            message.value = (if (archived) R.string.action_archive else R.string.action_unarchive) to emptyList()
            token.value += 1
            // The viewer always shows the active filter's contents, so the
            // photo leaves the local list either way.
            photos.value = photos.value.filterNot { it.id == photoId }
        }
    }

    private fun fail(e: Exception) {
        message.value = R.string.sync_failed to listOf(e.message ?: "?")
        token.value += 1
    }
}
