package com.pocketgallery.ui.rules

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pocketgallery.R
import com.pocketgallery.data.rules.RuleAction
import com.pocketgallery.data.rules.RuleCondition
import com.pocketgallery.data.model.StyleTag

/** Human-readable summaries for the rule list and the dry-run preview. */
object RuleSummaries {

    @Composable
    fun condition(cond: RuleCondition): String = when (cond.type) {
        RuleCondition.Type.SIZE -> {
            val min = cond.minKb?.let { "≥ ${it}KB" } ?: ""
            val max = cond.maxKb?.let { "≤ ${it}KB" } ?: ""
            stringResource(R.string.cond_size) + " " + listOf(min, max).filter { it.isNotBlank() }.joinToString(" ")
        }
        RuleCondition.Type.DATE_MONTH ->
            stringResource(R.string.cond_month) + " " + (cond.month ?: 0)
        RuleCondition.Type.DATE_YEAR ->
            stringResource(R.string.cond_year) + " " + (cond.year ?: 0)
        RuleCondition.Type.DATE_RANGE ->
            stringResource(R.string.cond_range) +
                " ${cond.fromMs ?: 0}…${cond.toMs ?: 0}"
        RuleCondition.Type.STYLE ->
            stringResource(R.string.cond_style) + " " + styleName(cond.style ?: StyleTag.UNKNOWN)
        RuleCondition.Type.ALBUM -> stringResource(R.string.cond_album)
        RuleCondition.Type.FOLDER ->
            stringResource(R.string.cond_folder) + " " + (cond.folder ?: "")
        RuleCondition.Type.OCR_TEXT -> {
            val parts = buildList {
                cond.minLines?.let { add(stringResource(R.string.cond_ocr_lines, it)) }
                cond.minChars?.let { add(stringResource(R.string.cond_ocr_chars, it)) }
            }
            stringResource(R.string.cond_ocr_text) + " " + parts.joinToString(" · ")
        }
        else -> "" // unknown/null enum value from old JSON: never crash the list
    }

    @Composable
    fun action(action: RuleAction): String = when (action.type) {
        RuleAction.Type.OCR -> stringResource(R.string.act_ocr)
        RuleAction.Type.COMPRESS -> {
            val target = action.targetKb?.let { " ${it}KB" } ?: ""
            stringResource(R.string.act_compress) + target
        }
        RuleAction.Type.ADD_TO_ALBUM -> stringResource(R.string.act_add_album)
        RuleAction.Type.ARCHIVE -> stringResource(R.string.act_archive)
        RuleAction.Type.DELETE -> "" // retired: old rules are filtered on decode
        else -> ""
    }

    @Composable
    fun styleName(style: StyleTag): String = stringResource(
        when (style) {
            StyleTag.UNKNOWN -> R.string.style_unknown
            StyleTag.SCREENSHOTISH -> R.string.style_screenshot
            StyleTag.PLAIN_PHOTO -> R.string.style_plain
            StyleTag.HEAVY_TEXT -> R.string.style_heavy_text
            StyleTag.WATERMARK_ONLY -> R.string.style_watermark
        },
    )

    @Composable
    fun planOf(actions: List<RuleAction>): String {
        var out = ""
        for (a in actions) {
            if (out.isNotEmpty()) out += " + "
            out += action(a)
        }
        return out
    }
}
