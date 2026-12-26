package com.pocketgallery.ui.originals

import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.WriteRequests
import com.pocketgallery.data.settings.GridDensity
import com.pocketgallery.ui.common.Format
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Kept originals manager: lists backup copies paired with their compressed
 * targets, groups by month/year/folder, restores a selection in one batch
 * (skipping anything no longer restorable) and deletes selected backup copies
 * with one confirmation.
 */
class OriginalsViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository

    data class Progress(val done: Int, val total: Int)
    data class Message(val res: Int, val args: List<Any> = emptyList())

    data class UiState(
        val entries: List<OriginalEntry> = emptyList(),
        val selection: Set<Long> = emptySet(),
        val grouping: OriginalGrouping = OriginalGrouping.MONTH,
        val working: Progress? = null,
        val message: Message? = null,
    )

    private val entries = MutableStateFlow<List<OriginalEntry>>(emptyList())
    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val grouping = MutableStateFlow(OriginalGrouping.MONTH)
    private val working = MutableStateFlow<Progress?>(null)
    private val messageState = MutableStateFlow<Message?>(null)
    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> = pendingWrite
    /** Remaining id chunks; each PendingIntent is created only when its turn starts. */
    private val pendingWriteChunks = ArrayDeque<List<Long>>()

    val gridColumns: StateFlow<Int> = repo.settings.gridColumns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GridDensity.LEVELS.first())

    val state: StateFlow<UiState> = combine(
        entries,
        selection,
        grouping,
        combine(working, messageState) { w, m -> w to m },
    ) { list, sel, group, wm ->
        UiState(
            entries = list,
            selection = sel,
            grouping = group,
            working = wm.first,
            message = wm.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private data class RestorePair(val backupId: Long, val targetId: Long)
    private data class PendingRestore(val todo: List<RestorePair>, val skipped: Int)
    private var pendingRestore: PendingRestore? = null
    private var job: Job? = null

    init {
        viewModelScope.launch {
            repo.observeOriginalBackups().collect { backs ->
                val targets = runCatching {
                    repo.photos(backs.mapNotNull { it.backupOfPhotoId }.distinct())
                }.getOrDefault(emptyList<PhotoEntity>())
                val byId = targets.associateBy { it.id }
                val items = backs.map { backup ->
                    OriginalEntry(backup, backup.backupOfPhotoId?.let(byId::get))
                }
                entries.value = items
                val alive = items.map { it.backupId }.toSet()
                selection.value = selection.value.intersect(alive)
            }
        }
    }

    fun setGrouping(value: OriginalGrouping) {
        grouping.value = value
    }

    fun toggleItem(id: Long) {
        selection.value = selection.value.let { if (id in it) it - id else it + id }
    }

    fun toggleGroup(ids: List<Long>) {
        if (ids.isEmpty()) return
        val current = selection.value
        selection.value = if (ids.all { it in current }) {
            current - ids.toSet()
        } else {
            current + ids.toSet()
        }
    }

    fun clearSelection() {
        selection.value = emptySet()
    }

    fun toggleSelectAll() {
        val all = entries.value.map { it.backupId }
        if (all.isEmpty()) return
        selection.value = if (all.all { it in selection.value }) emptySet() else all.toSet()
    }

    /** Plan + get MediaStore write consent in chunks of at most 1000 URIs. */
    fun requestRestore() {
        if (working.value != null) return
        val chosen = entries.value.filter { it.backupId in selection.value }
        if (chosen.isEmpty()) return
        val restorable = chosen.filter { it.restorable && it.targetId != null }
        val skipped = chosen.size - restorable.size
        if (restorable.isEmpty()) {
            messageState.value = Message(
                R.string.originals_restore_none,
                listOf<Any>(Format.count(skipped)),
            )
            return
        }
        pendingRestore = PendingRestore(
            todo = restorable.map { RestorePair(it.backupId, it.targetId!!) },
            skipped = skipped,
        )
        pendingWriteChunks.clear()
        pendingWriteChunks.addAll(WriteRequests.chunks(restorable.map { it.targetId!! }))
        launchNextWriteChunk()
    }

    /** Creates only the next chunk's PendingIntent — never pre-builds siblings. */
    private fun launchNextWriteChunk() {
        val chunk = pendingWriteChunks.removeFirstOrNull() ?: return
        viewModelScope.launch {
            try {
                pendingWrite.value = repo.prepareWrite(chunk)
            } catch (e: CancellationException) {
                pendingRestore = null
                pendingWriteChunks.clear()
                throw e
            } catch (e: Exception) {
                pendingRestore = null
                pendingWriteChunks.clear()
                messageState.value = Message(
                    R.string.selection_write_failed,
                    listOf<Any>(e.message ?: "?"),
                )
            }
        }
    }

    fun onWriteResult(granted: Boolean) {
        pendingWrite.value = null
        if (!granted) {
            pendingRestore = null
            pendingWriteChunks.clear()
            messageState.value = Message(R.string.originals_write_denied)
            return
        }
        if (pendingWriteChunks.isNotEmpty()) {
            launchNextWriteChunk()
            return
        }
        val plan = pendingRestore ?: return
        pendingRestore = null
        startRestore(plan)
    }

    private fun startRestore(plan: PendingRestore) {
        if (plan.todo.isEmpty()) return
        job = viewModelScope.launch {
            var restored = 0
            var skipped = plan.skipped
            var failed = 0
            working.value = Progress(0, plan.todo.size)
            try {
                plan.todo.forEachIndexed { index, pair ->
                    try {
                        val ok = withContext(Dispatchers.IO) {
                            Container.originals.restore(pair.backupId, pair.targetId)
                        }
                        if (ok) restored++ else skipped++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed++
                    }
                    working.value = Progress(index + 1, plan.todo.size)
                }
                messageState.value = Message(
                    R.string.originals_restore_done,
                    listOf<Any>(
                        Format.count(restored),
                        Format.count(skipped),
                        Format.count(failed),
                    ),
                )
            } finally {
                working.value = null
                selection.value = emptySet()
                job = null
            }
        }
    }

    /** One confirmed delete of the selected backup original copies only. */
    fun confirmDiscard() {
        if (working.value != null) return
        val chosen = entries.value.filter { it.backupId in selection.value }
        if (chosen.isEmpty()) return
        working.value = Progress(0, chosen.size)
        viewModelScope.launch {
            var removed = 0
            var freed = 0L
            try {
                for ((index, entry) in chosen.withIndex()) {
                    try {
                        val ok = withContext(Dispatchers.IO) {
                            Container.originals.discard(entry.backupId)
                        }
                        if (ok) {
                            removed++
                            freed += entry.bytes
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Keep counting; failed items remain listed for a retry.
                    }
                    working.value = Progress(index + 1, chosen.size)
                }
                messageState.value = Message(
                    R.string.originals_delete_done,
                    listOf<Any>(Format.count(removed), Format.bytes(freed)),
                )
            } finally {
                working.value = null
                selection.value = emptySet()
            }
        }
    }

    fun consumeMessage() {
        messageState.value = null
    }

    override fun onCleared() {
        job?.cancel()
        super.onCleared()
    }
}
