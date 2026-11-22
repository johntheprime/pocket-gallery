package com.pocketgallery.ui.rules

import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.RuleEntity
import com.pocketgallery.data.rules.ExecutionResult
import com.pocketgallery.data.rules.PlannedChange
import com.pocketgallery.data.rules.RuleAction
import com.pocketgallery.data.rules.RuleCondition
import com.pocketgallery.data.rules.RuleEngine
import com.pocketgallery.data.rules.RulePayload
import com.pocketgallery.data.rules.RuleRunner
import com.pocketgallery.data.rules.WriteScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Rules list + dry-run/execute flow (phase 4). Nothing runs automatically:
 * every apply goes through the mandatory dry-run preview and a confirm.
 */
class RulesViewModel(app: Application) : AndroidViewModel(app) {

    private val runner = Container.ruleRunner
    private val repo = Container.repository

    sealed interface Phase {
        data object Idle : Phase
        data class DryRun(val plans: List<PlannedChange>) : Phase
        data class Running(val done: Int, val total: Int) : Phase
        data class Done(
            val result: ExecutionResult,
        ) : Phase
    }

    data class UiState(
        val rules: List<RuleEntity> = emptyList(),
        val albums: List<AlbumEntity> = emptyList(),
        val message: Int? = null,
        val messageArgs: List<Any> = emptyList(),
        val token: Int = 0,
    )

    private val phase = MutableStateFlow<Phase>(Phase.Idle)
    private val message = MutableStateFlow<Triple<Int, List<Any>, Int>?>(null)

    /** Non-null → UI launches the MediaStore write-consent dialog. */
    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> = pendingWrite
    private var pendingWritePlans: List<PlannedChange>? = null

    val state: StateFlow<UiState> = combine(
        repo.observeRules(), repo.observeAlbums(), message,
    ) { rules, albums, msg ->
        UiState(
            rules = rules,
            albums = albums,
            message = msg?.first,
            messageArgs = msg?.second ?: emptyList(),
            token = msg?.third ?: 0,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    val phaseState: StateFlow<Phase> = phase

    fun consumeMessage() {
        message.value = null
    }

    fun saveRule(
        ruleId: Long?,
        name: String,
        enabled: Boolean,
        payload: RulePayload,
        sortOrder: Int,
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val existing = ruleId?.let { repo.rules().firstOrNull { r -> r.id == ruleId } }
            repo.saveRule(
                RuleEntity(
                    id = ruleId ?: 0,
                    name = name.ifBlank { "Rule" },
                    sortOrder = sortOrder,
                    enabled = enabled,
                    conditionsJson = RuleEngine.encodeConditions(payload.conditions),
                    actionsJson = RuleEngine.encodeActions(payload.actions),
                    createdAtMs = existing?.createdAtMs ?: now,
                    updatedAtMs = now,
                ),
            )
            message.value = Triple(R.string.rule_saved, emptyList<Any>(), nextToken())
        }
    }

    fun deleteRule(ruleId: Long) {
        viewModelScope.launch { repo.deleteRule(ruleId) }
    }

    fun setEnabled(rule: RuleEntity, enabled: Boolean) {
        viewModelScope.launch { repo.saveRule(rule.copy(enabled = enabled, updatedAtMs = System.currentTimeMillis())) }
    }

    /** Swap display order with the neighbor (cumulative order matters). */
    fun reorder(ruleId: Long, delta: Int) {
        viewModelScope.launch {
            val rules = repo.rules()
            val index = rules.indexOfFirst { it.id == ruleId }
            val other = index + delta
            if (index < 0 || other < 0 || other >= rules.size) return@launch
            val a = rules[index]
            val b = rules[other]
            repo.saveRule(a.copy(sortOrder = b.sortOrder))
            repo.saveRule(b.copy(sortOrder = a.sortOrder))
        }
    }

    /** Mandatory dry-run before any apply. */
    fun prepareDryRun(ruleId: Long?) {
        viewModelScope.launch {
            try {
                val all = repo.rules()
                val scope = if (ruleId == null) all else all.filter { it.id == ruleId }
                if (scope.isEmpty()) {
                    message.value = Triple(R.string.rule_dry_run_empty, emptyList<Any>(), nextToken())
                    return@launch
                }
                val membership = runner.albumMembership()
                val plans = runner.dryRun(repo.imagesForRules(), scope, membership)
                phase.value = Phase.DryRun(plans)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                phase.value = Phase.Idle
                message.value = Triple(R.string.rules_run_failed, emptyList<Any>(), nextToken())
            }
        }
    }

    /** Confirmed apply of the last dry-run. */
    fun confirmRun() {
        val plans = (phase.value as? Phase.DryRun)?.plans ?: return
        val writeIds = WriteScope.writePhotoIds(plans)
        if (writeIds.isEmpty()) {
            executePlans(plans)
            return
        }
        viewModelScope.launch {
            try {
                pendingWritePlans = plans
                pendingWrite.value = repo.prepareWrite(writeIds)
            } catch (e: Exception) {
                // Could not request (e.g. consent already held): try anyway.
                executePlans(plans)
            }
        }
    }

    /** Result of the system write-consent dialog. */
    fun onWriteRequestResult(granted: Boolean) {
        pendingWrite.value = null
        val plans = pendingWritePlans
        pendingWritePlans = null
        if (plans == null) return
        if (granted) {
            executePlans(plans)
        } else {
            phase.value = Phase.Idle
            message.value = Triple(R.string.selection_write_denied, emptyList(), nextToken())
        }
    }

    private fun executePlans(plans: List<PlannedChange>) {
        phase.value = Phase.Running(0, plans.size)
        viewModelScope.launch {
            try {
                val globalTarget = Container.settings.compression.first().targetKb
                val result = runner.execute(
                    plans = plans,
                    globalTargetKb = globalTarget,
                    onProgress = { done, total ->
                        phase.value = Phase.Running(done, total)
                    },
                )
                runCatching { runner.purgeOldBackups() }
                phase.value = Phase.Done(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                phase.value = Phase.Idle
                message.value = Triple(R.string.rules_run_failed, emptyList<Any>(), nextToken())
            }
        }
    }

    fun cancelDryRun() {
        if (phase.value is Phase.DryRun) phase.value = Phase.Idle
    }

    fun consumePhase() {
        if (phase.value is Phase.Done) phase.value = Phase.Idle
    }

    private fun nextToken(): Int = (message.value?.third ?: 0) + 1
}
