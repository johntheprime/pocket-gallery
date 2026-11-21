package com.pocketgallery.ui.rules

import android.app.Application
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.RuleEntity
import com.pocketgallery.data.rules.RuleEngine
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.theme.withDockClearance

/**
 * Rules list (phase 4): cumulative order shown with reorder arrows, per-rule
 * run-now and run-all — every run goes through the dry-run preview first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(
    app: Application,
    onEditRule: (ruleId: Long?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    vm: RulesViewModel = viewModel(factory = VMFactory.of { RulesViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val phase by vm.phaseState.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) {
        val done = phase as? RulesViewModel.Phase.Done
        vm.notifyTrashDone(done?.deletePhotoIds?.size ?: 0)
        vm.consumePhase()
    }

    val writeRequest by vm.writeRequest.collectAsState()
    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> vm.onWriteRequestResult(result.resultCode == Activity.RESULT_OK) }

    LaunchedEffect(writeRequest) {
        writeRequest?.let { pending ->
            try {
                writeLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            } catch (e: Exception) {
                vm.onWriteRequestResult(false)
            }
        }
    }

    LaunchedEffect(phase) {
        val p = phase
        if (p is RulesViewModel.Phase.Done) {
            snackbar.showSnackbar(
                context.getString(R.string.rules_run_done, p.result.processed, p.result.failed),
                duration = SnackbarDuration.Long,
            )
            val ids = p.deletePhotoIds
            if (ids.isNotEmpty()) {
                runCatching {
                    val pi = com.pocketgallery.Container.repository.prepareTrash(ids)
                    trashLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                }.onFailure {
                    vm.notifyTrashDone(0)
                    vm.consumePhase()
                }
            } else {
                vm.consumePhase()
            }
        }
    }

    LaunchedEffect(state.token) {
        val msg = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(
            context.getString(msg, *state.messageArgs.toTypedArray()),
            duration = SnackbarDuration.Short,
        )
        vm.consumeMessage()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_rules)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.action_cancel))
                    }
                },
                actions = {
                    IconButton(onClick = { vm.prepareDryRun(null) }) {
                        Icon(Icons.Default.PlayArrow, stringResource(R.string.rules_run_all))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = { onEditRule(null) }) {
                Icon(Icons.Default.Add, stringResource(R.string.rule_new))
            }
        },
    ) { padding ->
        if (state.rules.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp)) {
                Text(
                    stringResource(R.string.rules_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = padding.withDockClearance(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.rules, key = { it.id }) { rule ->
                    RuleCard(
                        rule = rule,
                        index = state.rules.indexOfFirst { it.id == rule.id },
                        count = state.rules.size,
                        onToggle = { vm.setEnabled(rule, it) },
                        onRun = { vm.prepareDryRun(rule.id) },
                        onEdit = { onEditRule(rule.id) },
                        onDelete = { vm.deleteRule(rule.id) },
                        onMoveUp = { vm.reorder(rule.id, -1) },
                        onMoveDown = { vm.reorder(rule.id, +1) },
                    )
                }
            }
        }
    }

    // --- mandatory dry-run preview ---------------------------------------
    when (val p = phase) {
        is RulesViewModel.Phase.DryRun -> DryRunDialog(
            plans = p.plans,
            onConfirm = vm::confirmRun,
            onDismiss = vm::cancelDryRun,
        )
        is RulesViewModel.Phase.Running -> RunningOverlay(p.done, p.total)
        else -> Unit
    }
}

@Composable
private fun RuleCard(
    rule: RuleEntity,
    index: Int,
    count: Int,
    onToggle: (Boolean) -> Unit,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    rule.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = rule.enabled, onCheckedChange = onToggle)
            }
            val payload = RuleEngine.decodePayload(rule.conditionsJson, rule.actionsJson)
            for (cond in payload.conditions) {
                Text(
                    "· " + RuleSummaries.condition(cond),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            for (action in payload.actions) {
                Text(
                    "→ " + RuleSummaries.action(action),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onMoveUp, enabled = index > 0) {
                    Icon(Icons.Default.ArrowUpward, null, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onMoveDown, enabled = index < count - 1) {
                    Icon(Icons.Default.ArrowDownward, null, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onRun) {
                    Icon(Icons.Default.PlayArrow, stringResource(R.string.rule_run_now))
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, stringResource(R.string.rule_edit))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, stringResource(R.string.rule_delete))
                }
            }
        }
    }
}

@Composable
private fun DryRunDialog(
    plans: List<com.pocketgallery.data.rules.PlannedChange>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val deleteCount = plans.count { plan ->
        com.pocketgallery.data.rules.RuleEngine.project(plan.actions).delete
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rule_dry_run_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.rule_dry_run_summary, plans.size),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (deleteCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.rule_delete_warning, deleteCount),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (plans.isEmpty()) {
                    Text(stringResource(R.string.rule_dry_run_empty))
                } else {
                    LazyColumn(Modifier.height(260.dp)) {
                        items(plans) { plan ->
                            Column(Modifier.padding(vertical = 2.dp)) {
                                Text(
                                    plan.photo.displayName,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    RuleSummaries.planOf(plan.actions),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = plans.isNotEmpty()) {
                Text(stringResource(R.string.rule_dry_run_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun RunningOverlay(done: Int, total: Int) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.rules_run_progress, done, total)) },
        text = {
            LinearProgressIndicator(
                progress = if (total > 0) done.toFloat() / total else 0f,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        },
    )
}
