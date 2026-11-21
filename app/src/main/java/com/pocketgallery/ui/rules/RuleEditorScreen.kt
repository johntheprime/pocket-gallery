package com.pocketgallery.ui.rules

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.rules.RuleAction
import com.pocketgallery.data.rules.RuleCondition
import com.pocketgallery.data.rules.RuleEngine
import com.pocketgallery.data.rules.RulePayload
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.theme.DockBottomClearance

/**
 * Rule builder (phase 4): condition/action pickers, cumulative semantics are
 * enforced by the engine, not here. Save persists JSON into `rules`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleEditorScreen(
    app: Application,
    ruleId: Long?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    vm: RulesViewModel = viewModel(factory = VMFactory.of { RulesViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current

    val editing = remember(ruleId) {
        state.rules.firstOrNull { it.id == ruleId }
    }
    var name by rememberSaveable(ruleId) { mutableStateOf(editing?.name ?: "") }
    var enabled by rememberSaveable(ruleId) { mutableStateOf(editing?.enabled ?: true) }
    val conditions = remember(ruleId) {
        editing?.let {
            RuleEngine.decodeConditions(it.conditionsJson).toMutableStateList()
        } ?: mutableStateListOf<RuleCondition>()
    }
    val actions = remember(ruleId) {
        editing?.let {
            RuleEngine.decodeActions(it.actionsJson).toMutableStateList()
        } ?: mutableStateListOf<RuleAction>()
    }
    var showConditionDialog by remember { mutableStateOf<RuleCondition?>(null) }
    var showActionDialog by remember { mutableStateOf<RuleAction?>(null) }
    var editingConditionIndex by remember { mutableStateOf(-1) }
    var editingActionIndex by remember { mutableStateOf(-1) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (ruleId == null) R.string.rule_new else R.string.rule_edit)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.action_cancel))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = DockBottomClearance)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.rule_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.rule_enabled),
                    modifier = Modifier.padding(start = 12.dp),
                )
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }

            Text(stringResource(R.string.rule_conditions), style = MaterialTheme.typography.titleSmall)
            conditions.forEachIndexed { index, cond ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(
                        onClick = {
                            editingConditionIndex = index
                            showConditionDialog = cond
                        },
                        label = { Text(RuleSummaries.condition(cond)) },
                    )
                    IconButton(onClick = { conditions.removeAt(index) }) {
                        Icon(Icons.Default.Close, null)
                    }
                }
            }
            Button(onClick = { editingConditionIndex = -1; showConditionDialog = RuleCondition(RuleCondition.Type.SIZE) }) {
                Text(stringResource(R.string.rule_add_condition))
            }

            Text(stringResource(R.string.rule_actions), style = MaterialTheme.typography.titleSmall)
            actions.forEachIndexed { index, action ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(
                        onClick = {
                            editingActionIndex = index
                            showActionDialog = action
                        },
                        label = { Text(RuleSummaries.action(action)) },
                    )
                    IconButton(onClick = { actions.removeAt(index) }) {
                        Icon(Icons.Default.Close, null)
                    }
                }
            }
            Button(onClick = { editingActionIndex = -1; showActionDialog = RuleAction(RuleAction.Type.COMPRESS) }) {
                Text(stringResource(R.string.rule_add_action))
            }

            Spacer(Modifier.fillMaxWidth().padding(top = 8.dp))
            Button(
                onClick = {
                    vm.saveRule(
                        ruleId = ruleId,
                        name = name,
                        enabled = enabled,
                        payload = RulePayload(conditions.toList(), actions.toList()),
                        sortOrder = editing?.sortOrder ?: (state.rules.size),
                    )
                    onBack()
                },
                enabled = name.isNotBlank() && actions.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.action_ok))
            }
        }
    }

    showConditionDialog?.let { initial ->
        ConditionDialog(
            albums = state.albums,
            initial = if (editingConditionIndex >= 0) initial else null,
            onDismiss = { showConditionDialog = null },
            onConfirm = { built ->
                if (editingConditionIndex >= 0) {
                    conditions[editingConditionIndex] = built
                } else {
                    conditions.add(built)
                }
                showConditionDialog = null
            },
        )
    }

    showActionDialog?.let { initial ->
        ActionDialog(
            albums = state.albums,
            initial = if (editingActionIndex >= 0) initial else null,
            onDismiss = { showActionDialog = null },
            onConfirm = { built ->
                if (editingActionIndex >= 0) {
                    actions[editingActionIndex] = built
                } else {
                    actions.add(built)
                }
                showActionDialog = null
            },
        )
    }
}
