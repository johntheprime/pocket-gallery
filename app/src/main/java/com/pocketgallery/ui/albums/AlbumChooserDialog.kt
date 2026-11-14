package com.pocketgallery.ui.albums

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
 * Multi-select chooser shown from the gallery selection bar. Only custom
 * albums appear: system albums mirror MediaStore buckets, so membership is
 * automatic and "adding" to them is meaningless. An optional new-album name
 * field creates one on confirm.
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
                if (custom.isNotEmpty()) {
                    Text(
                        stringResource(R.string.album_custom_hint),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                LazyColumn(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    items(custom, key = { it.id }) { album ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(
                                checked = album.id in chosen,
                                onCheckedChange = { checked ->
                                    chosen = if (checked) chosen + album.id else chosen - album.id
                                },
                            )
                            Text(album.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(chosen.toList(), newName.ifBlank { null }) },
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
