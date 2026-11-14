package com.pocketgallery.ui.scan

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.ui.common.VMFactory

/**
 * Manual OCR scan screen (docs/PLAN.md phase 3): processes every indexed
 * image lacking OCR results; resumable; manual trigger only, never automatic.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(
    app: Application,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    vm: ScanViewModel = viewModel(factory = VMFactory.of { ScanViewModel(app) }),
) {
    val state by vm.state.collectAsState()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.action_cancel))
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(R.string.scan_pending, state.pendingCount),
                    style = MaterialTheme.typography.titleMedium,
                )

                if (state.running) {
                    Text(
                        stringResource(R.string.scan_running),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.scanTotal > 0) {
                        LinearProgressIndicator(
                            progress = (state.done / state.scanTotal.toFloat()).coerceIn(0f, 1f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            stringResource(
                                R.string.scan_progress,
                                state.done,
                                state.scanTotal.toInt(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    OutlinedButton(onClick = vm::cancelScan) {
                        Text(stringResource(R.string.scan_cancel))
                    }
                } else {
                    if (state.pendingCount == 0) {
                        Text(
                            stringResource(R.string.scan_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Button(
                            onClick = vm::startScan,
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text(stringResource(R.string.scan_start))
                        }
                    }
                }
            }
        }
    }
}
