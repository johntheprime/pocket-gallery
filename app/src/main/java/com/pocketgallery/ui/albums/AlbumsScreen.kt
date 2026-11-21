package com.pocketgallery.ui.albums

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.theme.withDockClearance

/**
 * Album list (phase 2): system albums (buckets) + custom albums, with
 * creation and deletion of the custom kind.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumsScreen(
    app: Application,
    onOpenAlbum: (albumId: Long) -> Unit,
    modifier: Modifier = Modifier,
    vm: AlbumsViewModel = viewModel(factory = VMFactory.of { AlbumsViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.token) {
        val msg = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(context.getString(msg), duration = SnackbarDuration.Short)
        vm.consumeMessage()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_albums)) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Default.Add, stringResource(R.string.album_new))
            }
        },
    ) { padding ->
        val split = AlbumSections.split(state.albums)
        val system = split.active.filter { it.isSystem }
        val custom = split.active.filterNot { it.isSystem }
        val systemHeader = stringResource(R.string.album_system_hint)
        val customHeader = stringResource(R.string.album_custom_hint)
        var showArchivedAlbums by remember { mutableStateOf(false) }
        // The album list can exceed the viewport, so it must live in a lazy
        // scrollable container — a plain Column clipped the tail (bug: albums
        // were not scrollable).
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = padding.withDockClearance(),
        ) {
            albumGroup(
                title = systemHeader,
                albums = system,
                counts = state.memberCounts,
                onClick = onOpenAlbum,
                onArchive = { album -> vm.setArchived(album.id, true) },
            )
            albumGroup(
                title = customHeader,
                albums = custom,
                counts = state.memberCounts,
                onClick = onOpenAlbum,
                onArchive = { album -> vm.setArchived(album.id, true) },
            )
            if (split.archived.isNotEmpty()) {
                item(key = "archived-header") {
                    Text(
                        stringResource(R.string.album_archived_section, split.archived.size),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showArchivedAlbums = !showArchivedAlbums }
                            .padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                if (showArchivedAlbums) {
                    albumGroup(
                        title = null,
                        albums = split.archived,
                        counts = state.memberCounts,
                        onClick = onOpenAlbum,
                        onArchive = { album -> vm.setArchived(album.id, false) },
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateAlbumDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name ->
                vm.createAlbum(name)
                showCreateDialog = false
            },
        )
    }
}

private fun LazyListScope.albumGroup(
    title: String?,
    albums: List<com.pocketgallery.data.db.entity.AlbumEntity>,
    counts: Map<Long, Int>,
    onClick: (Long) -> Unit,
    onArchive: (com.pocketgallery.data.db.entity.AlbumEntity) -> Unit,
) {
    if (albums.isEmpty()) return
    if (title != null) {
        item(key = "header-$title") {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
            )
        }
    }
    items(albums, key = { it.id }) { album ->
        ListItem(
            headlineContent = { Text(album.name) },
            supportingContent = {
                Text(counts[album.id]?.toString() ?: "0")
            },
            leadingContent = {
                Icon(
                    if (album.isSystem) Icons.Default.Folder else Icons.Default.PhotoLibrary,
                    contentDescription = null,
                )
            },
            trailingContent = {
                IconButton(onClick = { onArchive(album) }) {
                    Icon(
                        if (album.archived) Icons.Default.Unarchive else Icons.Default.Archive,
                        contentDescription = stringResource(
                            if (album.archived) R.string.action_unarchive else R.string.action_archive,
                        ),
                    )
                }
            },
            modifier = Modifier.clickable { onClick(album.id) },
        )
    }
}

@Composable
private fun CreateAlbumDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.album_new)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.album_name_hint)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onCreate(name) }) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
