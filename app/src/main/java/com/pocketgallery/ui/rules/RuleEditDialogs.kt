package com.pocketgallery.ui.rules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import com.pocketgallery.data.model.StyleTag
import com.pocketgallery.data.rules.RuleAction
import com.pocketgallery.data.rules.RuleCondition
import java.time.LocalDate
import java.time.ZoneId

/**
 * Condition / action parameter pickers for the rule builder (phase 4).
 * Each type renders only its own fields; confirm returns a built model.
 */
@Composable
fun ConditionDialog(
    albums: List<AlbumEntity>,
    initial: RuleCondition?,
    onDismiss: () -> Unit,
    onConfirm: (RuleCondition) -> Unit,
) {
    var type by remember { mutableStateOf(initial?.type ?: RuleCondition.Type.SIZE) }
    var minKb by remember { mutableStateOf(initial?.minKb?.toString() ?: "") }
    var maxKb by remember { mutableStateOf(initial?.maxKb?.toString() ?: "") }
    var month by remember { mutableStateOf(initial?.month?.toString() ?: "") }
    var year by remember { mutableStateOf(initial?.year?.toString() ?: "") }
    var from by remember { mutableStateOf(initial?.fromMs?.let { toDateString(it) } ?: "") }
    var to by remember { mutableStateOf(initial?.toMs?.let { toDateString(it) } ?: "") }
    var style by remember { mutableStateOf(initial?.style ?: StyleTag.HEAVY_TEXT) }
    var albumId by remember { mutableStateOf(initial?.albumId ?: albums.firstOrNull()?.id) }
    var folder by remember { mutableStateOf(initial?.folder ?: "") }
    var minLines by remember { mutableStateOf(initial?.minLines?.toString() ?: "") }
    var minChars by remember { mutableStateOf(initial?.minChars?.toString() ?: "") }
    var rangeInvalid by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rule_add_condition)) },
        text = {
            // One scroll container only: nesting a LazyColumn inside a
            // verticalScroll Column throws "measured with an infinity maximum
            // height constraints" (the reported Add condition crash).
            LazyColumn(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                // Type selector
                items(RuleCondition.Type.entries, key = { "type-${it.name}" }) { t ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { type = t },
                    ) {
                        RadioButton(selected = type == t, onClick = { type = t })
                        Text(
                            when (t) {
                                RuleCondition.Type.SIZE -> stringResource(R.string.cond_size)
                                RuleCondition.Type.DATE_MONTH -> stringResource(R.string.cond_month)
                                RuleCondition.Type.DATE_YEAR -> stringResource(R.string.cond_year)
                                RuleCondition.Type.DATE_RANGE -> stringResource(R.string.cond_range)
                                RuleCondition.Type.STYLE -> stringResource(R.string.cond_style)
                                RuleCondition.Type.ALBUM -> stringResource(R.string.cond_album)
                                RuleCondition.Type.FOLDER -> stringResource(R.string.cond_folder)
                                RuleCondition.Type.OCR_TEXT -> stringResource(R.string.cond_ocr_text)
                            },
                        )
                    }
                }
                when (type) {
                    RuleCondition.Type.SIZE -> item(key = "fields-size") {
                        Column {
                            OutlinedTextField(
                                value = minKb, onValueChange = { minKb = it },
                                label = { Text(stringResource(R.string.cond_size_min)) },
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = maxKb, onValueChange = { maxKb = it },
                                label = { Text(stringResource(R.string.cond_size_max)) },
                                singleLine = true,
                            )
                        }
                    }
                    RuleCondition.Type.DATE_MONTH -> item(key = "fields-month") {
                        OutlinedTextField(
                            value = month, onValueChange = { month = it },
                            label = { Text(stringResource(R.string.cond_month)) },
                            singleLine = true,
                        )
                    }
                    RuleCondition.Type.DATE_YEAR -> item(key = "fields-year") {
                        OutlinedTextField(
                            value = year, onValueChange = { year = it },
                            label = { Text(stringResource(R.string.cond_year)) },
                            singleLine = true,
                        )
                    }
                    RuleCondition.Type.DATE_RANGE -> item(key = "fields-range") {
                        Column {
                            OutlinedTextField(
                                value = from, onValueChange = { from = it },
                                label = { Text(stringResource(R.string.cond_range_from)) },
                                isError = rangeInvalid,
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = to, onValueChange = { to = it },
                                label = { Text(stringResource(R.string.cond_range_to)) },
                                isError = rangeInvalid,
                                singleLine = true,
                            )
                            if (rangeInvalid) {
                                Text(
                                    stringResource(R.string.cond_range_invalid),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                    RuleCondition.Type.STYLE -> items(
                        StyleTag.entries,
                        key = { "style-${it.name}" },
                    ) { s ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { style = s },
                        ) {
                            RadioButton(selected = style == s, onClick = { style = s })
                            Text(RuleSummaries.styleName(s))
                        }
                    }
                    RuleCondition.Type.ALBUM -> items(albums, key = { "album-${it.id}" }) { album ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { albumId = album.id },
                        ) {
                            RadioButton(
                                selected = albumId == album.id,
                                onClick = { albumId = album.id },
                            )
                            Text(album.name)
                        }
                    }
                    RuleCondition.Type.FOLDER -> item(key = "fields-folder") {
                        OutlinedTextField(
                            value = folder, onValueChange = { folder = it },
                            label = { Text(stringResource(R.string.cond_folder_hint)) },
                            singleLine = true,
                        )
                    }
                    RuleCondition.Type.OCR_TEXT -> item(key = "fields-ocr-text") {
                        Column {
                            Text(
                                stringResource(R.string.cond_ocr_text_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = minLines, onValueChange = { minLines = it },
                                label = { Text(stringResource(R.string.cond_ocr_min_lines)) },
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = minChars, onValueChange = { minChars = it },
                                label = { Text(stringResource(R.string.cond_ocr_min_chars)) },
                                singleLine = true,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val built = buildCondition(
                    type, minKb, maxKb, month, year, from, to, style, albumId, folder,
                    minLines, minChars,
                ) { rangeInvalid = it } ?: return@TextButton
                onConfirm(built)
            }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun buildCondition(
    type: RuleCondition.Type,
    minKb: String,
    maxKb: String,
    month: String,
    year: String,
    from: String,
    to: String,
    style: StyleTag,
    albumId: Long?,
    folder: String,
    minLines: String,
    minChars: String,
    setRangeInvalid: (Boolean) -> Unit,
): RuleCondition? = when (type) {
    RuleCondition.Type.SIZE -> RuleCondition(
        type = type,
        minKb = minKb.toLongOrNull(),
        maxKb = maxKb.toLongOrNull(),
    )
    RuleCondition.Type.DATE_MONTH -> RuleCondition(type = type, month = month.toIntOrNull())
    RuleCondition.Type.DATE_YEAR -> RuleCondition(type = type, year = year.toIntOrNull())
    RuleCondition.Type.DATE_RANGE -> {
        val zone = ZoneId.systemDefault()
        val f = parseDate(from, zone)
        val t = parseDate(to, zone)
        if (f == null || t == null) {
            setRangeInvalid(true)
            null
        } else {
            setRangeInvalid(false)
            RuleCondition(type = type, fromMs = f, toMs = t)
        }
    }
    RuleCondition.Type.STYLE -> RuleCondition(type = type, style = style)
    RuleCondition.Type.ALBUM -> RuleCondition(type = type, albumId = albumId)
    RuleCondition.Type.FOLDER -> RuleCondition(type = type, folder = folder.trim())
    RuleCondition.Type.OCR_TEXT -> {
        val lines = minLines.toIntOrNull()?.coerceAtLeast(1)
        val chars = minChars.toIntOrNull()?.coerceAtLeast(1)
        // At least one threshold is required; a condition with no threshold
        // would match every photo, which is never what the user meant.
        if (lines == null && chars == null) {
            RuleCondition(type = type, minLines = 1)
        } else {
            RuleCondition(type = type, minLines = lines, minChars = chars)
        }
    }
}

@Composable
fun ActionDialog(
    albums: List<AlbumEntity>,
    initial: RuleAction?,
    onDismiss: () -> Unit,
    onConfirm: (RuleAction) -> Unit,
) {
    var type by remember {
        mutableStateOf(
            initial?.type?.takeIf { it in RuleAction.Type.SELECTABLE }
                ?: RuleAction.Type.COMPRESS,
        )
    }
    var targetKb by remember { mutableStateOf(initial?.targetKb?.toString() ?: "") }
    var albumId by remember { mutableStateOf(initial?.albumId ?: albums.firstOrNull()?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rule_add_action)) },
        text = {
            // Single lazy container — see ConditionDialog above.
            LazyColumn(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                items(RuleAction.Type.SELECTABLE, key = { "type-${it.name}" }) { t ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { type = t },
                    ) {
                        RadioButton(selected = type == t, onClick = { type = t })
                        Text(
                            when (t) {
                                RuleAction.Type.OCR -> stringResource(R.string.act_ocr)
                                RuleAction.Type.COMPRESS -> stringResource(R.string.act_compress)
                                RuleAction.Type.ADD_TO_ALBUM -> stringResource(R.string.act_add_album)
                                RuleAction.Type.ARCHIVE -> stringResource(R.string.act_archive)
                                else -> "" // DELETE is retired and not selectable
                            },
                        )
                    }
                }
                if (type == RuleAction.Type.COMPRESS) {
                    item(key = "fields-compress") {
                        OutlinedTextField(
                            value = targetKb, onValueChange = { targetKb = it },
                            label = { Text(stringResource(R.string.act_compress_target)) },
                            singleLine = true,
                        )
                    }
                }
                if (type == RuleAction.Type.ADD_TO_ALBUM) {
                    items(albums, key = { "album-${it.id}" }) { album ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { albumId = album.id },
                        ) {
                            RadioButton(
                                selected = albumId == album.id,
                                onClick = { albumId = album.id },
                            )
                            Text(album.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (type) {
                    RuleAction.Type.COMPRESS ->
                        onConfirm(RuleAction(type, targetKb = targetKb.toIntOrNull()))
                    RuleAction.Type.ADD_TO_ALBUM -> {
                        albumId?.let { onConfirm(RuleAction(type, albumId = it)) }
                    }
                    else -> onConfirm(RuleAction(type))
                }
            }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun toDateString(ms: Long): String =
    java.time.Instant.ofEpochMilli(ms)
        .atZone(java.time.ZoneId.systemDefault())
        .toLocalDate().toString()

private fun parseDate(text: String, zone: ZoneId): Long? = runCatching {
    LocalDate.parse(text.trim())
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()
}.getOrNull()
