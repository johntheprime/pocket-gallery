package com.pocketgallery.ui.detail

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Session-scoped state for the "Compare OCR engines" sheet. Holds preview runs
 * in memory per photo so switching between already-run engines is instant;
 * nothing touches the database until [applySelected] is confirmed.
 */
class OcrCompareController(
    private val scope: CoroutineScope,
    private val runner: suspend (PhotoEntity, OcrEngineChoice) -> OcrPreview?,
    private val applier: suspend (PhotoEntity, OcrPreview) -> OcrStatus,
) {

    data class UiState(
        val open: Boolean = false,
        val photoId: Long? = null,
        val selected: OcrEngineChoice? = null,
        val running: OcrEngineChoice? = null,
        val previews: Map<OcrEngineChoice, OcrPreview> = emptyMap(),
        val failed: OcrEngineChoice? = null,
        val timedOut: Boolean = false,
        val applying: Boolean = false,
        val applyDone: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var runJob: Job? = null
    private var runToken: Int = 0

    fun open(photo: PhotoEntity) {
        if (_state.value.photoId != photo.id) {
            cancelRun()
            _state.value = UiState(open = true, photoId = photo.id)
        } else {
            _state.update { it.copy(open = true) }
        }
    }

    fun close() {
        cancelRun()
        _state.update { it.copy(open = false, applyDone = false) }
    }

    /** Shows the already-saved text (the baseline) without running OCR. */
    fun selectSaved() {
        _state.update { it.copy(selected = null, failed = null, timedOut = false) }
    }

    /** Selects a cached result immediately, or runs [choice] once to get one. */
    fun select(photo: PhotoEntity, choice: OcrEngineChoice, forceRerun: Boolean = false) {
        if (_state.value.photoId != photo.id) open(photo)
        val cached = _state.value.previews[choice]
        if (!forceRerun && cached != null) {
            _state.update { it.copy(selected = choice, failed = null, timedOut = false) }
            return
        }
        if (_state.value.running == choice) return
        runJob?.cancel()
        val token = ++runToken
        runJob = scope.launch {
            _state.update {
                it.copy(selected = choice, running = choice, failed = null, timedOut = false)
            }
            try {
                val preview = runner(photo, choice)
                if (token != runToken) return@launch
                _state.update { current ->
                    if (preview != null) {
                        current.copy(
                            previews = current.previews + (choice to preview),
                            selected = choice,
                        )
                    } else {
                        current.copy(failed = choice, timedOut = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (token == runToken) {
                    _state.update { it.copy(failed = choice, timedOut = false) }
                }
            } finally {
                if (token == runToken) {
                    _state.update { it.copy(running = null) }
                }
            }
        }
    }

    fun cancelRun() {
        runToken++
        runJob?.cancel()
        runJob = null
        _state.update { it.copy(running = null) }
    }

    /** Persists the selected preview without re-running OCR; closes on success. */
    fun applySelected(photo: PhotoEntity, onApplied: (OcrStatus) -> Unit = {}) {
        val choice = _state.value.selected ?: return
        val preview = _state.value.previews[choice] ?: return
        if (_state.value.applying) return
        scope.launch {
            _state.update { it.copy(applying = true) }
            try {
                val status = applier(photo, preview)
                if (status != OcrStatus.FAILED) {
                    _state.update { it.copy(applying = false, open = false, applyDone = true) }
                    onApplied(status)
                } else {
                    _state.update { it.copy(applying = false, failed = choice, timedOut = false) }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(applying = false) }
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(applying = false) }
            }
        }
    }

    fun consumeApplyDone() {
        _state.update { it.copy(applyDone = false) }
    }
}
