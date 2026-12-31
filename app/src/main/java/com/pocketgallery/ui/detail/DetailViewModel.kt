package com.pocketgallery.ui.detail

import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.GalleryRepository
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.embedding.RegionCrop
import com.pocketgallery.data.settings.SearchFileNameDisplay
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrHighlight
import com.pocketgallery.data.settings.ResultLimit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Detail viewer over a list of photo ids. Keeps the pager, OCR lines and
 * score labels in sync, and owns the roaming trail used by "Link neighbor
 * photos" and "Find similar" so back always returns to the previous frame.
 */
class DetailViewModel(
    app: Application,
    private val photoIds: List<Long>,
    startIndex: Int,
    private val highlightQuery: String? = null,
    private val initialPhotos: List<PhotoEntity> = emptyList(),
) : AndroidViewModel(app) {

    data class UiState(
        val photoIds: List<Long> = emptyList(),
        val loaded: Map<Long, PhotoEntity> = emptyMap(),
        val index: Int = 0,
        val message: Int? = null,
        val messageArgs: List<Any> = emptyList(),
        val token: Int = 0,
        val loading: Boolean = false,
        val guideVisible: Boolean = false,
    ) {
        val photosCount: Int get() = photoIds.size
        val currentPhoto: PhotoEntity? get() = photoIds.getOrNull(index)?.let { loaded[it] }
    }

    private val initialSeed = seedDetailPhotos(photoIds, initialPhotos)
    private val session = DetailSession(photoIds, startIndex)
    private val pages = DetailPages(
        initialIds = if (initialSeed.isNotEmpty()) initialSeed.map { it.id } else emptyList(),
        initialPhotos = initialSeed,
    )
    private val index = MutableStateFlow(
        if (initialSeed.isEmpty()) {
            session.currentIndex
        } else {
            session.startIndex.coerceIn(0, initialSeed.lastIndex)
        },
    )
    private val message = MutableStateFlow<Pair<Int, List<Any>>?>(null)
    private val token = MutableStateFlow(0)
    private val loading = MutableStateFlow(initialSeed.isEmpty())
    private val guide = MutableStateFlow(false)

    private val stateFlow: StateFlow<UiState> = combine(
        pages.ids,
        pages.loaded,
        index,
        combine(message, token) { m, t -> m to t },
        combine(loading, guide) { l, g -> l to g },
    ) { ids, loaded, idx, msg, flags ->
        UiState(
            photoIds = ids,
            loaded = loaded,
            index = idx,
            message = msg.first?.first,
            messageArgs = msg.first?.second ?: emptyList(),
            token = msg.second,
            loading = flags.first,
            guideVisible = flags.second,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        // Publish the seeded photo synchronously so the first frame never
        // renders the "Couldn't load this photo" failure state.
        UiState(
            photoIds = pages.ids.value,
            loaded = pages.loaded.value,
            index = index.value,
            loading = loading.value,
        ),
    )

    val state: StateFlow<UiState> get() = stateFlow

    private fun currentId(): Long? = pages.ids.value.getOrNull(index.value)

    private fun currentPhoto(): PhotoEntity? = currentId()?.let { pages.get(it) }

    /** Persisted default engine; prefilled in the manual OCR chooser. */
    val defaultOcrEngine: StateFlow<OcrEngineChoice> =
        Container.settings.ocrEngine.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            OcrEngineChoice.DEFAULT,
        )

    /** Grid density for the grouped similar-results screen. */
    val gridColumns: StateFlow<Int> =
        Container.settings.gridColumns.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            com.pocketgallery.data.settings.GridDensity.LEVELS.first(),
        )

    /** Advanced filename overlay (only shown for photos opened from search). */
    val searchFileNameDisplay: StateFlow<SearchFileNameDisplay> =
        Container.settings.searchFileNameDisplay.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            SearchFileNameDisplay(),
        )

    /** OCR lines of the currently viewed photo (direct text selection). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val lines: StateFlow<List<OcrLineEntity>> = combine(pages.ids, index) { ids, idx ->
        ids.getOrNull(idx)
    }.flatMapLatest { photoId ->
        if (photoId == null) {
            flowOf(emptyList())
        } else {
            Container.db.ocrLineDao().observeByPhoto(photoId)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** True while the manual per-photo OCR runs. */
    private val ocrRunningState = MutableStateFlow(false)
    val ocrRunning: StateFlow<Boolean> get() = ocrRunningState

    private val previewRunner = com.pocketgallery.data.ocr.OcrPreviewRunner(app)

    /** In-memory engine previews for the viewer's Compare OCR sheet. */
    val compareOcr = OcrCompareController(
        scope = viewModelScope,
        runner = { photo, choice -> previewRunner.run(photo, choice) },
        applier = { photo, preview -> applyPreviewResult(photo, preview) },
    )

    private suspend fun applyPreviewResult(
        photo: PhotoEntity,
        preview: com.pocketgallery.data.ocr.OcrPreview,
    ): com.pocketgallery.data.model.OcrStatus {
        val status = withContext(Dispatchers.IO) {
            val pipeline = Container.createOcrPipeline(preview.choice)
            try {
                pipeline.persistResult(photo.id, preview.kept, preview.rawCount)
            } finally {
                pipeline.close()
            }
        }
        if (status != com.pocketgallery.data.model.OcrStatus.FAILED) {
            Container.repository.photo(photo.id)?.let { refreshed ->
                pages.put(refreshed)
            }
            message.value = R.string.ocr_compare_applied to emptyList()
            token.value += 1
        }
        return status
    }

    /**
     * True while browsing the full gallery around the current photo (the
     * viewer's "link neighbor photos" action). Back returns to the previous
     * list — search results, similar results, or the last linked frame.
     */
    private val neighbors = MutableStateFlow(false)
    val neighborsMode: StateFlow<Boolean> get() = neighbors

    /** True while browsing CLIP-similar photos for the current image. */
    private val similar = MutableStateFlow(false)
    val similarMode: StateFlow<Boolean> get() = similar

    /** Ignore-color ("black & white") similarity; persisted setting. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shapePriority: StateFlow<Boolean> =
        Container.repository.settings.similarShapePriority.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            false,
        )

    private val similarScoresState = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val similarScores: StateFlow<Map<Long, Float>> get() = similarScoresState

    private val similarThresholdState = MutableStateFlow(GalleryRepository.SIMILAR_MIN_SCORE)
    val similarThreshold: StateFlow<Float> get() = similarThresholdState
    private var similarJob: kotlinx.coroutines.Job? = null
    /** The photo whose similar set is currently open (threshold re-queries). */
    private var similarSourceId: Long? = null
    /** The source photo itself, shown on top of similar results and as a shortcut. */
    private val similarSourceState = MutableStateFlow<PhotoEntity?>(null)
    val similarSource: StateFlow<PhotoEntity?> get() = similarSourceState

    /** Every match down to the exploration floor; the grid groups these. */
    private val similarRowsState = MutableStateFlow<List<GalleryRepository.SimilarPhoto>>(emptyList())
    val similarResults: StateFlow<List<GalleryRepository.SimilarPhoto>> get() = similarRowsState

    /**
     * The grouped grid is shown while [similar] is true and the pager is closed.
     * Tapping a grid cell opens the pager; back from the pager returns here.
     */
    private val similarGridState = MutableStateFlow(false)
    val similarGrid: StateFlow<Boolean> get() = similarGridState

    /**
     * One-shot pager jump request. Both the initial start page and the
     * trail restore use it. The fields are named so callers cannot mix up the
     * sequence number with the target page.
     */
    data class PagerJump(val seq: Int, val page: Int)

    private val jump = MutableStateFlow(PagerJump(1, session.startIndex))
    val jumpRequest: StateFlow<PagerJump> get() = jump
    private var jumpSeq = 1

    /** Rectangular region selection mode in the viewer. */
    private val regionSelectingState = MutableStateFlow(false)
    val regionSelecting: StateFlow<Boolean> get() = regionSelectingState
    private val regionBusyState = MutableStateFlow(false)
    val regionBusy: StateFlow<Boolean> get() = regionBusyState
    private var regionJob: kotlinx.coroutines.Job? = null

    /** Non-null when the current similar set is a region query, not a full photo. */
    private val similarRegionState = MutableStateFlow<RegionCrop.NormRect?>(null)
    val similarRegion: StateFlow<RegionCrop.NormRect?> get() = similarRegionState
    private val similarSourceSizeState = MutableStateFlow<Pair<Int, Int>?>(null)
    val similarSourceSize: StateFlow<Pair<Int, Int>?> get() = similarSourceSizeState

    /** A complete viewer frame; pushing one before a list swap makes back lossless. */
    private data class Snapshot(
        val photoIds: List<Long>,
        val index: Int,
        val neighbors: Boolean,
        val similar: Boolean,
        val similarGrid: Boolean,
        val similarRows: List<GalleryRepository.SimilarPhoto>,
        val similarScores: Map<Long, Float>,
        val similarRegion: RegionCrop.NormRect?,
        val similarSourceSize: Pair<Int, Int>?,
    )

    private val trail = ViewerTrail<Snapshot>()
    /** Observable trail depth so chrome can offer a one-tap exit when nested. */
    private val trailDepthState = MutableStateFlow(0)
    val trailDepth: StateFlow<Int> get() = trailDepthState

    private fun syncTrailDepth() {
        trailDepthState.value = trail.depth
    }

    private fun snapshot(): Snapshot = Snapshot(
        photoIds = pages.ids.value,
        index = index.value,
        neighbors = neighbors.value,
        similar = similar.value,
        similarGrid = similarGridState.value,
        similarRows = similarRowsState.value,
        similarScores = similarScoresState.value,
        similarRegion = similarRegionState.value,
        similarSourceSize = similarSourceSizeState.value,
    )

    private fun pushCurrent() {
        trail.push(snapshot())
        syncTrailDepth()
    }

    private fun restore(frame: Snapshot) {
        pages.setIds(frame.photoIds)
        neighbors.value = frame.neighbors
        similar.value = frame.similar
        similarGridState.value = frame.similarGrid
        similarRowsState.value = frame.similarRows
        similarScoresState.value = frame.similarScores
        similarRegionState.value = frame.similarRegion
        similarSourceSizeState.value = frame.similarSourceSize
        val safe = frame.index.coerceIn(0, (frame.photoIds.size - 1).coerceAtLeast(0))
        session.select(safe)
        index.value = safe
        jumpSeq += 1
        jump.value = PagerJump(jumpSeq, safe)
        ensurePage(safe)
    }

    /**
     * Line indices matched by the search query this viewer was opened from
     * (search-result reverse lookup); empty outside search.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val matchedLines: StateFlow<Set<Int>> = lines.map { list ->
        OcrHighlight.matchedPositions(list.map { it.text }, highlightQuery)
            .mapNotNull { list.getOrNull(it)?.lineIndex }
            .toSet()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Non-null → the UI launches the MediaStore write-consent dialog. */
    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> get() = pendingWrite

    /** In-place writes share one consent launcher: know which job to resume. */
    private enum class PendingWriteOp { COMPRESS, RESTORE }
    private var pendingWriteOp = PendingWriteOp.COMPRESS

    /** Original copy id → compressed photo id, waiting for write consent. */
    private var pendingRestore: Pair<Long, Long>? = null

    /** True while the current photo is being compressed/restored in place. */
    private val compressState = MutableStateFlow(false)
    val compressing: StateFlow<Boolean> get() = compressState

    init {
        if (initialSeed.isNotEmpty()) session.select(index.value)
        viewModelScope.launch {
            try {
                // The gallery and search callers already hand over full rows;
                // only query Room when the seed is missing or partial.
                if (!seedCoversRequest(photoIds, initialSeed)) {
                    val loaded = withContext(Dispatchers.IO) {
                        Container.repository.photos(photoIds)
                    }
                    if (loaded.isNotEmpty()) {
                        val anchorId = currentId()
                        val keep = if (anchorId != null) {
                            loaded.indexOfFirst { it.id == anchorId }
                        } else {
                            -1
                        }
                        val target = if (keep >= 0) keep
                        else session.startIndex.coerceIn(0, loaded.lastIndex)
                        pages.setIds(loaded.map { it.id }, loaded)
                        session.select(target)
                        index.value = target
                    } else if (pages.ids.value.isEmpty()) {
                        message.value = R.string.detail_load_failed to emptyList()
                        token.value += 1
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (pages.ids.value.isEmpty()) {
                    message.value = R.string.detail_load_failed to listOf<Any>(e.message ?: "?")
                    token.value += 1
                }
            } finally {
                loading.value = false
            }
        }
        viewModelScope.launch {
            similarThresholdState.value =
                Container.repository.settings.similarMinScorePercent.first() / 100f
        }
        viewModelScope.launch {
            val seen = runCatching { Container.settings.viewerGuideSeen.first() }.getOrDefault(false)
            guide.value = !seen
        }
    }

    /** First-run viewer tips are shown once; dismiss persists the flag. */
    fun dismissViewerGuide() {
        if (!guide.value) return
        guide.value = false
        viewModelScope.launch {
            runCatching { Container.settings.setViewerGuideSeen(true) }
        }
    }

    private val loadingIds = mutableSetOf<Long>()

    fun setIndex(i: Int) {
        session.select(i)
        index.value = i
        ensurePage(i)
    }

    /** Fetch the small window of full photo rows around [pageIndex] if missing. */
    fun ensurePage(pageIndex: Int) {
        val missing = DetailPageMath.missingIds(
            ids = pages.ids.value,
            center = pageIndex,
            radius = PAGE_PREFETCH_RADIUS,
            loaded = pages.loaded.value.keys + loadingIds,
        )
        if (missing.isEmpty()) return
        loadingIds.addAll(missing)
        viewModelScope.launch {
            try {
                val rows = withContext(Dispatchers.IO) {
                    Container.repository.photos(missing)
                }
                pages.putAll(rows)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the placeholder; a later page change retries.
            } finally {
                loadingIds.removeAll(missing.toSet())
            }
        }
    }

    /**
     * Link neighbor photos: swap the pager to the full library around the
     * current photo, keeping the same photo. The previous list is pushed so
     * back returns to it (and linking from similar results / neighbors can
     * repeat without limit). Loading ids only and fetching full rows around
     * the current page keeps this instant on 20k+ libraries.
     */
    fun enterNeighbors() {
        if (neighbors.value) return
        viewModelScope.launch {
            try {
                val ids = withContext(Dispatchers.IO) {
                    Container.repository.galleryIds()
                }
                // Read the current id after the await: swiping while the id
                // list loads must link from where the user actually is.
                val anchorId = currentId() ?: return@launch
                val target = ids.indexOf(anchorId)
                if (target < 0) return@launch
                pushCurrent()
                similar.value = false
                similarGridState.value = false
                neighbors.value = true
                pages.setIds(ids)
                session.select(target)
                index.value = target
                jumpSeq += 1
                jump.value = PagerJump(jumpSeq, target)
                ensurePage(target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    /**
     * Go back one step in the roaming trail. Returns false when there is no
     * previous frame (the caller then leaves the viewer).
     */
    fun exitNeighbors(): Boolean {
        val frame = trail.pop() ?: return false
        syncTrailDepth()
        restore(frame)
        return true
    }

    /** Alias for callers that pop one trail step. */
    fun goBack(): Boolean = exitNeighbors()

    /**
     * Leave the entire roaming trail at once. Returns true when there was a
     * nested trail to clear (the caller then pops the viewer route); false when
     * the viewer was opened directly from a root tab.
     */
    fun exitAll(): Boolean {
        val hadFrames = trail.clear()
        syncTrailDepth()
        return hadFrames
    }

    /**
     * Find semantically similar photos (CLIP embedding) and show them as a
     * confidence-grouped grid. Results are collected down to
     * [GalleryRepository.SIMILAR_EXPLORE_FLOOR] so the grid can fold the bands
     * below the user's default threshold instead of hiding them.
     */
    fun findSimilar() {
        if (similar.value) return
        val sourceId = currentId() ?: return
        viewModelScope.launch {
            val limit = ResultLimit.effective(
                Container.repository.settings.resultLimit.first(),
            )
            val shapePriority = Container.repository.settings.similarShapePriority.first()
            val results = Container.repository.similarPhotos(
                sourceId,
                limit = limit,
                minScore = GalleryRepository.SIMILAR_EXPLORE_FLOOR,
                relativeMin = 0f,
                shapePriority = shapePriority,
            )
            if (results.isEmpty()) {
                message.value = R.string.detail_no_similar to emptyList()
                token.value += 1
                return@launch
            }
            pushCurrent()
            similarSourceId = sourceId
            similarSourceState.value = runCatching { Container.repository.photo(sourceId) }.getOrNull()
            similarRegionState.value = null
            similarSourceSizeState.value = null
            similarThresholdState.value =
                Container.repository.settings.similarMinScorePercent.first() / 100f
            neighbors.value = false
            similar.value = true
            similarGridState.value = true
            similarRowsState.value = results
            similarScoresState.value = results.associate { it.photo.id to it.score }
        }
    }

    /** Enter rectangular region selection for the currently viewed photo. */
    fun enterRegionSelect() {
        val photo = currentPhoto() ?: return
        if (photo.isVideo) return
        regionSelectingState.value = true
    }

    fun cancelRegionSelect() {
        regionJob?.cancel()
        regionJob = null
        regionBusyState.value = false
        regionSelectingState.value = false
    }

    /**
     * Embed the rectangle selected by the user and rank the whole gallery
     * against that region with the same two-stage hybrid scorer.
     */
    fun searchRegion(region: RegionCrop.NormRect) {
        if (!region.valid || regionBusyState.value) return
        val sourceId = currentId() ?: return
        val source = currentPhoto() ?: return
        regionJob?.cancel()
        regionBusyState.value = true
        regionJob = viewModelScope.launch {
            try {
                val limit = ResultLimit.effective(
                    Container.repository.settings.resultLimit.first(),
                )
                val result = Container.repository.similarPhotosForRegion(
                    photoId = sourceId,
                    region = region,
                    limit = limit,
                    minScore = GalleryRepository.SIMILAR_EXPLORE_FLOOR,
                    relativeMin = 0f,
                    shapePriority = Container.repository.settings.similarShapePriority.first(),
                )
                if (result.rows.isEmpty()) {
                    message.value = R.string.detail_no_similar to emptyList()
                    token.value += 1
                    return@launch
                }
                pushCurrent()
                similarSourceId = sourceId
                similarSourceState.value = source
                similarRegionState.value = region
                similarSourceSizeState.value =
                    if (result.displayedWidth > 0 && result.displayedHeight > 0) {
                        result.displayedWidth to result.displayedHeight
                    } else {
                        RegionDisplay.displayedSize(getApplication(), source)
                    }
                // Region-to-full-photo cosine scores sit lower than full-to-full;
                // fold bands below 60% by default so confident area matches show first.
                similarThresholdState.value = REGION_FOLD_THRESHOLD
                neighbors.value = false
                similar.value = true
                similarGridState.value = true
                similarRowsState.value = result.rows
                similarScoresState.value = result.rows.associate { it.photo.id to it.score }
                regionSelectingState.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                regionBusyState.value = false
            }
        }
    }

    /**
     * Jump from similar results (grid or an opened similar photo) to the
     * source/original photo. The current similar frame is pushed first so Back
     * returns to exactly where the user was checking.
     */
    fun openOriginal() {
        val source = similarSourceState.value ?: return
        viewModelScope.launch {
            try {
                val ids = withContext(Dispatchers.IO) { Container.repository.galleryIds() }
                val target = ids.indexOf(source.id)
                pushCurrent()
                similar.value = false
                similarGridState.value = false
                neighbors.value = true
                if (target >= 0) {
                    pages.setIds(ids)
                    session.select(target)
                    index.value = target
                    jumpSeq += 1
                    jump.value = PagerJump(jumpSeq, target)
                    ensurePage(target)
                } else {
                    pages.setIds(listOf(source.id), listOf(source))
                    session.select(0)
                    index.value = 0
                    jumpSeq += 1
                    jump.value = PagerJump(jumpSeq, 0)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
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
        val photos = rows.map { it.photo }
        pages.setIds(photos.map { it.id }, photos)
        session.select(target)
        index.value = target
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
        val sourceId = similarSourceId ?: return
        similarJob?.cancel()
        similarJob = viewModelScope.launch {
            // Same exploration window as the grouped grid: the slider is a pure
            // floor, so 50% really means 50% instead of being cut by the old
            // relative-to-best filter.
            val limit = ResultLimit.effective(
                Container.repository.settings.resultLimit.first(),
            )
            val region = similarRegionState.value
            val shapePriority = Container.repository.settings.similarShapePriority.first()
            val results = if (region != null) {
                Container.repository.similarPhotosForRegion(
                    sourceId,
                    region = region,
                    limit = limit,
                    minScore = clamped,
                    relativeMin = 0f,
                    shapePriority = shapePriority,
                ).rows
            } else {
                Container.repository.similarPhotos(
                    sourceId,
                    limit = limit,
                    minScore = clamped,
                    relativeMin = 0f,
                    shapePriority = shapePriority,
                )
            }
            if (results.isEmpty()) {
                similarScoresState.value = emptyMap()
                pages.setIds(emptyList())
                index.value = 0
                message.value = R.string.detail_no_similar to emptyList()
                token.value += 1
                return@launch
            }
            similarScoresState.value = results.associate { it.photo.id to it.score }
            similarRowsState.value = results
            val photos = results.map { it.photo }
            pages.setIds(photos.map { it.id }, photos)
            val safe = index.value.coerceIn(0, results.lastIndex)
            session.select(safe)
            index.value = safe
            jumpSeq += 1
            jump.value = PagerJump(jumpSeq, safe)
        }
    }

    /**
     * Toggle ignore-color similarity. Persists the choice and, while a
     * similar set is open, re-queries it so the grouping and scores reflect
     * the new ranking mode immediately (same flow as the threshold slider).
     */
    fun updateShapePriority(enabled: Boolean) {
        viewModelScope.launch {
            Container.repository.settings.setSimilarShapePriority(enabled)
            if (!similar.value) return@launch
            val sourceId = similarSourceId ?: return@launch
            similarJob?.cancel()
            similarJob = viewModelScope.launch {
                val limit = ResultLimit.effective(
                    Container.repository.settings.resultLimit.first(),
                )
                val region = similarRegionState.value
                val floor = if (region != null) REGION_FOLD_THRESHOLD
                else Container.repository.settings.similarMinScorePercent.first() / 100f
                val results = if (region != null) {
                    Container.repository.similarPhotosForRegion(
                        sourceId,
                        region = region,
                        limit = limit,
                        minScore = GalleryRepository.SIMILAR_EXPLORE_FLOOR,
                        relativeMin = 0f,
                        shapePriority = enabled,
                    ).rows
                } else {
                    Container.repository.similarPhotos(
                        sourceId,
                        limit = limit,
                        minScore = GalleryRepository.SIMILAR_EXPLORE_FLOOR,
                        relativeMin = 0f,
                        shapePriority = enabled,
                    )
                }
                similarThresholdState.value = floor
                similarRowsState.value = results
                similarScoresState.value = results.associate { it.photo.id to it.score }
                if (similarGridState.value) return@launch
                if (results.isEmpty()) {
                    similarScoresState.value = emptyMap()
                    pages.setIds(emptyList())
                    index.value = 0
                    message.value = R.string.detail_no_similar to emptyList()
                    token.value += 1
                    return@launch
                }
                val photos = results.map { it.photo }
                pages.setIds(photos.map { it.id }, photos)
                val safe = index.value.coerceIn(0, results.lastIndex)
                session.select(safe)
                index.value = safe
                jumpSeq += 1
                jump.value = PagerJump(jumpSeq, safe)
            }
        }
    }

    /**
     * Manual per-photo OCR. OCR only reads the file and writes the local
     * index, so it needs no MediaStore write consent and must never run the
     * compression path.
     */
    fun ocrCurrent(engine: OcrEngineChoice? = null) {
        val current = currentPhoto() ?: return
        if (current.isVideo || ocrRunningState.value) return
        ocrRunningState.value = true
        viewModelScope.launch {
            val screens = com.pocketgallery.ocr.OcrScreenKeeper.acquire()
            try {
                val status = withContext(Dispatchers.IO) {
                    val pipeline = Container.createOcrPipeline(engine)
                    try {
                        pipeline.recognizePhoto(current.id)
                    } finally {
                        pipeline.close()
                    }
                }
                Container.repository.photo(current.id)?.let { refreshed ->
                    pages.put(refreshed)
                }
                message.value = if (status == com.pocketgallery.data.model.OcrStatus.FAILED) {
                    R.string.selection_ocr_done to listOf<Any>(0, 1)
                } else {
                    R.string.selection_ocr_done to listOf<Any>(1, 0)
                }
                token.value += 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                screens.close()
                ocrRunningState.value = false
            }
        }
    }

    /** Compress the current photo in place (viewer bottom action). */
    fun compressCurrent() {
        val current = currentPhoto() ?: return
        if (current.isVideo || compressState.value) return
        pendingWriteOp = PendingWriteOp.COMPRESS
        pendingRestore = null
        viewModelScope.launch {
            // Probe first: owned photos and MANAGE_MEDIA devices write directly,
            // with no system dialog at all.
            if (Container.compressor.canWrite(current)) {
                doCompress(current)
                return@launch
            }
            try {
                pendingWrite.value = Container.repository.prepareWrite(current.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message.value = R.string.selection_write_failed to listOf(e.message ?: "?")
                token.value += 1
            }
        }
    }

    /** Result of the system write-consent dialog (detail compression / restore). */
    fun onWriteResult(granted: Boolean) {
        pendingWrite.value = null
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
        val current = currentPhoto() ?: return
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
                    Container.compressor.compress(photo, targetKb)
                }
                // Refresh the row so the info panel and grid reflect the new
                // size/compressed flag without leaving the viewer.
                Container.repository.photo(photo.id)?.let { refreshed ->
                    pages.put(refreshed)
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
            if (Container.compressor.canWrite(target)) {
                doRestore(backupId, targetId)
                return@launch
            }
            try {
                pendingWrite.value = Container.repository.prepareWrite(targetId)
            } catch (e: CancellationException) {
                pendingRestore = null
                pendingWriteOp = PendingWriteOp.COMPRESS
                throw e
            } catch (e: Exception) {
                pendingRestore = null
                pendingWriteOp = PendingWriteOp.COMPRESS
                message.value = R.string.selection_write_failed to listOf(e.message ?: "?")
                token.value += 1
            }
        }
    }

    private fun doRestore(backupId: Long, targetId: Long) {
        if (compressState.value) return
        compressState.value = true
        viewModelScope.launch {
            try {
                val idsBefore = pages.ids.value
                val viewedBackup = backupId in idsBefore
                val ok = withContext(Dispatchers.IO) {
                    Container.originals.restore(backupId, targetId)
                }
                if (!ok) {
                    message.value = R.string.detail_restore_failed to emptyList()
                    token.value += 1
                    return@launch
                }
                val refreshed = Container.repository.photo(targetId)
                if (refreshed != null) pages.put(refreshed)
                val newIds = idsBefore.filterNot { it == backupId }
                if (newIds.size != idsBefore.size) pages.setIds(newIds)
                if (viewedBackup && refreshed != null) {
                    val targetIndex = newIds.indexOf(targetId)
                    if (targetIndex >= 0) {
                        session.select(targetIndex)
                        index.value = targetIndex
                        jumpSeq += 1
                        jump.value = PagerJump(jumpSeq, targetIndex)
                    }
                }
                val safeIndex = index.value.coerceIn(0, (newIds.size - 1).coerceAtLeast(0))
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

    fun consumeMessage() {
        message.value = null
    }

    private fun fail(e: Exception) {
        message.value = R.string.sync_failed to listOf(e.message ?: "?")
        token.value += 1
    }

    companion object {
        /** Default fold line for area queries; full-photo queries use the settings value. */
        const val REGION_FOLD_THRESHOLD = 0.60f
    }
}
