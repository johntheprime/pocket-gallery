package com.pocketgallery.ui.albums

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.AlbumEntity

/**
 * Album id for a typed name (case-insensitive, trimmed), or null when it is a
 * new album. System albums are ignored: membership there is implicit.
 */
internal fun matchingAlbumId(albums: List<AlbumEntity>, name: String): Long? {
    val clean = name.trim()
    if (clean.isEmpty()) return null
    return albums.firstOrNull {
        !it.isSystem && it.name.equals(clean, ignoreCase = true)
    }?.id
}

/**
 * Multi-select chooser shown from the gallery selection bar. Only custom
 * albums appear: system albums mirror MediaStore buckets, so membership is
 * automatic and "adding" to them is meaningless.
 *
 * Every row (name included) toggles its album, and the text field creates a new
 * album — typing an existing album's name selects that album on confirm
 * instead of failing as a duplicate. Both paths can be combined in one action.
 */
@Composable
fun AlbumChooserDialog(
    albums: List<AlbumEntity>,
    onDismiss: () -> Unit,
    onConfirm: (albumIds: List<Long>, newAlbumName: String?) -> Unit,
) {
    val custom = albums.filterNot { it.isSystem }
    var chosen by remember { mutableStateOf(setOf<Long>()) }
    var newName by remember { mutableStateOf("") }

    fun toggle(id: Long) {
        chosen = if (id in chosen) chosen - id else chosen + id
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.album_choose)) },
        text = {
            Column {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.album_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.album_custom_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (custom.isEmpty()) {
                    Text(
                        stringResource(R.string.album_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .padding(top = 4.dp),
                    ) {
                        items(custom, key = { it.id }) { album ->
                            val selected = album.id in chosen
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = selected,
                                        onValueChange = { toggle(album.id) },
                                    )
                                    .padding(vertical = 2.dp),
                            ) {
                                Checkbox(checked = selected, onCheckedChange = null)
                                Text(
                                    album.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = chosen.isNotEmpty() || newName.isNotBlank(),
                onClick = { onConfirm(chosen.toList(), newName.trim().ifBlank { null }) },
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
