package com.pocketgallery.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.pocketgallery.data.compress.CompressHubSummary
import com.pocketgallery.data.media.OriginalsAlbum
import com.pocketgallery.data.detection.ObjectHeavyText
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrEngines
import com.pocketgallery.data.search.SearchHistory

private val Context.dataStore by preferencesDataStore(name = "pocketgallery_settings")

/** Incremental-indexer checkpoint (docs/PLAN.md phase 1). */
data class IndexState(
    /** Highest MediaStore _ID ever indexed; new rows have _id > this. */
    val maxIdSeen: Long = 0L,
    /** Highest DATE_MODIFIED (seconds) seen; catches edits to already-indexed rows. */
    val maxModifiedSec: Long = 0L,
)

/** Global compression defaults (phase 4); per-rule overrides live in rules. */
data class CompressionSettings(
    /** Global default target, kilobytes. */
    val targetKb: Int = 100,
    /** Quality floor — readability beats hitting the target (docs/CONTEXT.md §2). */
    val qualityFloor: Int = 40,
    /** Recommended batch: minimum recognized characters per photo. */
    val minChars: Int = 100,
)

/** Background automation: auto OCR + semantic image indexing. */
data class AutomationSettings(
    /** Start the OCR scan automatically after indexing (opt-in, off by default). */
    val autoOcr: Boolean = false,
    /** Start semantic image indexing automatically after indexing (cancellable). */
    val autoEmbedIndex: Boolean = true,
    /** Warn below 30% battery and stop automatic OCR at 25% when unplugged. */
    val ocrBatteryGateEnabled: Boolean = true,
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val BLOCKLIST = stringSetPreferencesKey("blocklist_folders")
        val INDEX_MAX_ID = longPreferencesKey("index_max_id")
        val INDEX_MAX_MODIFIED = longPreferencesKey("index_max_modified_sec")
        val COMPRESS_TARGET_KB = intPreferencesKey("compress_target_kb")
        val COMPRESS_MIN_CHARS = intPreferencesKey("compress_min_chars")
        val COMPRESS_HUB_SUMMARY = stringPreferencesKey("compress_hub_summary")
        val PENDING_OCR_TOTAL = longPreferencesKey("pending_ocr_scan_total")
        val PENDING_EMBED_TOTAL = longPreferencesKey("pending_embed_scan_total")
        val PENDING_OBJECT_TOTAL = longPreferencesKey("pending_object_scan_total")
        val OBJECT_HEAVY_TEXT_LINES = intPreferencesKey("object_heavy_text_lines")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val AUTO_OCR = booleanPreferencesKey("auto_ocr")
        val AUTO_EMBED_INDEX = booleanPreferencesKey("auto_embed_index")
        val OCR_BATTERY_GATE_ENABLED = booleanPreferencesKey("ocr_battery_gate_enabled")
        val ORIGINALS_ALBUM_NAME = stringPreferencesKey("originals_album_name")
        val SIMILAR_MIN_SCORE_PERCENT = intPreferencesKey("similar_min_score_percent")
        val SIMILAR_SHAPE_PRIORITY = booleanPreferencesKey("similar_shape_priority")
        val EMBEDDING_INDEX_FINGERPRINT = stringPreferencesKey("embedding_index_fingerprint")
        val EMBEDDING_PURGE_VERSION = intPreferencesKey("embedding_purge_version")
        val SEARCH_HISTORY = stringPreferencesKey("search_history")
        val THEME_STYLE = stringPreferencesKey("theme_style")
        val VIEWER_GUIDE_SEEN = booleanPreferencesKey("viewer_guide_seen")
        val DOCK_TRANSPARENCY = intPreferencesKey("dock_transparency_percent")
        val DOCK_ITEM_STYLE = stringPreferencesKey("dock_item_style")
        val USE_SYSTEM_OCR = booleanPreferencesKey("use_system_ocr")
        val OCR_ENGINE = stringPreferencesKey("ocr_engine")
        /** Bumped when a media sync adds photos, so a running OCR queue reprioritizes. */
        val SYNC_GENERATION = longPreferencesKey("sync_generation")
        val LONG_PRESS_SELECT = booleanPreferencesKey("long_press_select")
        val SELECTION_DRAG_HINT_ENABLED = booleanPreferencesKey("selection_drag_hint_enabled")
        val RESULT_LIMIT = intPreferencesKey("result_limit")
        val SEARCH_FILENAME_ENABLED = booleanPreferencesKey("search_filename_enabled")
        val SEARCH_FILENAME_SIZE_SP = intPreferencesKey("search_filename_size_sp")
        val SEARCH_FILENAME_COLOR = longPreferencesKey("search_filename_color")
    }

    val blocklist: Flow<Set<String>> =
        context.dataStore.data.map { it[Keys.BLOCKLIST] ?: emptySet() }

    suspend fun blocklistOnce(): Set<String> = blocklist.first()

    suspend fun setBlocklist(entries: Set<String>) {
        context.dataStore.edit { it[Keys.BLOCKLIST] = entries }
    }

    val indexState: Flow<IndexState> =
        context.dataStore.data.map { prefs ->
            IndexState(
                maxIdSeen = prefs[Keys.INDEX_MAX_ID] ?: 0L,
                maxModifiedSec = prefs[Keys.INDEX_MAX_MODIFIED] ?: 0L,
            )
        }

    suspend fun indexStateOnce(): IndexState = indexState.first()

    suspend fun saveIndexState(state: IndexState) {
        context.dataStore.edit {
            it[Keys.INDEX_MAX_ID] = state.maxIdSeen
            it[Keys.INDEX_MAX_MODIFIED] = state.maxModifiedSec
        }
    }

    val compression: Flow<CompressionSettings> =
        context.dataStore.data.map { prefs ->
            CompressionSettings(
                targetKb = prefs[Keys.COMPRESS_TARGET_KB] ?: 100,
                minChars = prefs[Keys.COMPRESS_MIN_CHARS] ?: 100,
            )
        }

    suspend fun setCompressionTargetKb(kb: Int) {
        context.dataStore.edit { it[Keys.COMPRESS_TARGET_KB] = kb.coerceAtLeast(20) }
    }

    suspend fun setCompressionMinChars(chars: Int) {
        context.dataStore.edit { it[Keys.COMPRESS_MIN_CHARS] = chars.coerceIn(0, 2000) }
    }

    /** Last calculated Compress hub summary, null on first-ever open. */
    val compressHubSummary: Flow<CompressHubSummary?> =
        context.dataStore.data.map { prefs ->
            CompressHubSummary.decode(prefs[Keys.COMPRESS_HUB_SUMMARY])
        }

    suspend fun setCompressHubSummary(summary: CompressHubSummary) {
        context.dataStore.edit { it[Keys.COMPRESS_HUB_SUMMARY] = summary.encode() }
    }

    /**
     * Scan bookkeeping for the resumable OCR progress screen (phase 3):
     * total items in the current scan pass vs. processed count in the DB.
     */
    val pendingOcrScanTotal: Flow<Long> =
        context.dataStore.data.map { it[Keys.PENDING_OCR_TOTAL] ?: 0L }

    suspend fun setPendingOcrScanTotal(total: Long) {
        context.dataStore.edit { it[Keys.PENDING_OCR_TOTAL] = total.coerceAtLeast(0) }
    }

    /** Total photos in the current semantic-index pass; lets the UI show % and ETA. */
    val pendingEmbedScanTotal: Flow<Long> =
        context.dataStore.data.map { it[Keys.PENDING_EMBED_TOTAL] ?: 0L }

    suspend fun setPendingEmbedScanTotal(total: Long) {
        context.dataStore.edit { it[Keys.PENDING_EMBED_TOTAL] = total.coerceAtLeast(0) }
    }

    /** Total photos in the current object-detection pass; lets the UI show % and ETA. */
    val pendingObjectScanTotal: Flow<Long> =
        context.dataStore.data.map { it[Keys.PENDING_OBJECT_TOTAL] ?: 0L }

    suspend fun setPendingObjectScanTotal(total: Long) {
        context.dataStore.edit { it[Keys.PENDING_OBJECT_TOTAL] = total.coerceAtLeast(0) }
    }

    /**
     * OCR line count at or above which automatic object detection skips a
     * photo as heavy-text. 0 disables the skip; default stays 3 lines.
     */
    val objectHeavyTextLines: Flow<Int> =
        context.dataStore.data.map { prefs ->
            ObjectHeavyText.sanitize(
                prefs[Keys.OBJECT_HEAVY_TEXT_LINES] ?: ObjectHeavyText.DEFAULT_LINES,
            )
        }

    suspend fun setObjectHeavyTextLines(lines: Int) {
        context.dataStore.edit {
            it[Keys.OBJECT_HEAVY_TEXT_LINES] = ObjectHeavyText.sanitize(lines)
        }
    }

    /** Gallery grid density (columns per row): 3, 4 or 8. */
    val gridColumns: Flow<Int> =
        context.dataStore.data.map { prefs ->
            GridDensity.sanitize(prefs[Keys.GRID_COLUMNS] ?: 3)
        }

    suspend fun setGridColumns(columns: Int) {
        context.dataStore.edit {
            it[Keys.GRID_COLUMNS] = GridDensity.sanitize(columns)
        }
    }

    val automation: Flow<AutomationSettings> =
        context.dataStore.data.map { prefs ->
            AutomationSettings(
                autoOcr = prefs[Keys.AUTO_OCR] ?: false,
                autoEmbedIndex = prefs[Keys.AUTO_EMBED_INDEX] ?: true,
                ocrBatteryGateEnabled = prefs[Keys.OCR_BATTERY_GATE_ENABLED] ?: true,
            )
        }

    suspend fun automationOnce(): AutomationSettings = automation.first()

    suspend fun setAutoOcr(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_OCR] = enabled }
    }

    suspend fun setAutoEmbedIndex(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_EMBED_INDEX] = enabled }
    }

    suspend fun setOcrBatteryGateEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.OCR_BATTERY_GATE_ENABLED] = enabled }
    }

    /** Default minimum similarity score (%) for "Find similar" results. */
    val similarMinScorePercent: Flow<Int> =
        context.dataStore.data.map { prefs ->
            (prefs[Keys.SIMILAR_MIN_SCORE_PERCENT] ?: 78).coerceIn(50, 99)
        }

    suspend fun setSimilarMinScorePercent(percent: Int) {
        context.dataStore.edit { it[Keys.SIMILAR_MIN_SCORE_PERCENT] = percent.coerceIn(50, 99) }
    }

    /**
     * Ignore-color ("black & white") similarity for Find similar: ranking is
     * dominated by the stored shape/outline descriptors instead of tone.
     */
    val similarShapePriority: Flow<Boolean> =
        context.dataStore.data.map { prefs -> prefs[Keys.SIMILAR_SHAPE_PRIORITY] ?: false }

    suspend fun setSimilarShapePriority(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SIMILAR_SHAPE_PRIORITY] = enabled }
    }

    /** Recipe label the semantic index was built with (model version + fingerprint). */
    suspend fun embeddingIndexFingerprintOnce(): String? =
        context.dataStore.data.first()[Keys.EMBEDDING_INDEX_FINGERPRINT]

    suspend fun setEmbeddingIndexFingerprint(fingerprint: String) {
        context.dataStore.edit { it[Keys.EMBEDDING_INDEX_FINGERPRINT] = fingerprint }
    }

    /** Last one-time degenerate-row sweep version applied to stored embeddings. */
    suspend fun embeddingPurgeVersionOnce(): Int =
        context.dataStore.data.first()[Keys.EMBEDDING_PURGE_VERSION] ?: 0

    suspend fun setEmbeddingPurgeVersion(version: Int) {
        context.dataStore.edit { it[Keys.EMBEDDING_PURGE_VERSION] = version }
    }

    /** Latest search queries, newest first; blank when none were run yet. */
    val searchHistory: Flow<List<String>> =
        context.dataStore.data.map { prefs ->
            SearchHistory.decode(prefs[Keys.SEARCH_HISTORY])
        }

    /** Records a query the user actually ran (IME search or opening a hit). */
    suspend fun addSearchQuery(query: String) {
        context.dataStore.edit { prefs ->
            val updated = SearchHistory.add(
                SearchHistory.decode(prefs[Keys.SEARCH_HISTORY]),
                query,
            )
            prefs[Keys.SEARCH_HISTORY] = SearchHistory.encode(updated)
        }
    }

    suspend fun removeSearchQuery(query: String) {
        context.dataStore.edit { prefs ->
            val updated = SearchHistory.remove(
                SearchHistory.decode(prefs[Keys.SEARCH_HISTORY]),
                query,
            )
            prefs[Keys.SEARCH_HISTORY] = SearchHistory.encode(updated)
        }
    }

    suspend fun clearSearchHistory() {
        context.dataStore.edit { it[Keys.SEARCH_HISTORY] = "" }
    }


    /** Appearance preset key (Meadow default); see ThemeStyle. */
    val themeStyle: Flow<String> =
        context.dataStore.data.map { prefs -> prefs[Keys.THEME_STYLE] ?: "meadow" }

    suspend fun setThemeStyle(styleKey: String) {
        context.dataStore.edit { it[Keys.THEME_STYLE] = styleKey }
    }

    /** Floating dock translucency and item display mode. */
    val dock: Flow<DockSettings> =
        context.dataStore.data.map { prefs ->
            DockSettings(
                transparencyPercent = DockSettings.sanitizeTransparency(
                    prefs[Keys.DOCK_TRANSPARENCY] ?: DockSettings.DEFAULT_TRANSPARENCY,
                ),
                itemStyle = DockItemStyle.fromKey(prefs[Keys.DOCK_ITEM_STYLE]),
            )
        }

    suspend fun setDockTransparencyPercent(percent: Int) {
        context.dataStore.edit {
            it[Keys.DOCK_TRANSPARENCY] = DockSettings.sanitizeTransparency(percent)
        }
    }

    suspend fun setDockItemStyle(style: DockItemStyle) {
        context.dataStore.edit { it[Keys.DOCK_ITEM_STYLE] = style.key }
    }

    /**
     * Default OCR engine for automatic scans and bulk re-runs. PaddleOCR is
     * the default; the legacy `use_system_ocr` boolean migrates to MIUI only
     * where the MIUI engine is actually available.
     */
    val ocrEngine: Flow<OcrEngineChoice> =
        context.dataStore.data.map { prefs ->
            val raw = OcrEngineChoice.fromPreferences(
                explicitKey = prefs[Keys.OCR_ENGINE],
                legacySystemOcr = prefs[Keys.USE_SYSTEM_OCR] == true,
            )
            OcrEngines.resolve(context, raw)
        }

    suspend fun ocrEngineOnce(): OcrEngineChoice = ocrEngine.first()

    suspend fun setOcrEngine(choice: OcrEngineChoice) {
        context.dataStore.edit {
            it[Keys.OCR_ENGINE] = choice.key
            it.remove(Keys.USE_SYSTEM_OCR)
        }
    }

    /** Increments whenever new photos are indexed; OCR queue watches this. */
    val syncGeneration: Flow<Long> =
        context.dataStore.data.map { it[Keys.SYNC_GENERATION] ?: 0L }

    suspend fun bumpSyncGeneration() {
        context.dataStore.edit { prefs ->
            prefs[Keys.SYNC_GENERATION] = (prefs[Keys.SYNC_GENERATION] ?: 0L) + 1
        }
    }

    /** Long-press to start photo selection; opt-out in Advanced settings. */
    val longPressSelect: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.LONG_PRESS_SELECT] ?: true }

    suspend fun setLongPressSelect(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LONG_PRESS_SELECT] = enabled }
    }

    /** Show the direction reminder while photo selection is active. */
    val selectionDragHintEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.SELECTION_DRAG_HINT_ENABLED] ?: true }

    suspend fun setSelectionDragHintEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SELECTION_DRAG_HINT_ENABLED] = enabled }
    }

    /** Cap for Find similar and each search result section (200/500/1000/All). */
    val resultLimit: Flow<Int> =
        context.dataStore.data.map { prefs ->
            ResultLimit.sanitize(prefs[Keys.RESULT_LIMIT] ?: ResultLimit.DEFAULT)
        }

    suspend fun setResultLimit(limit: Int) {
        context.dataStore.edit { it[Keys.RESULT_LIMIT] = ResultLimit.sanitize(limit) }
    }

    /** Optional filename overlay in search results (Advanced; default off). */
    val searchFileNameDisplay: Flow<SearchFileNameDisplay> =
        context.dataStore.data.map { prefs ->
            SearchFileNameDisplay(
                enabled = prefs[Keys.SEARCH_FILENAME_ENABLED] ?: false,
                sizeSp = SearchFileNameDisplay.sanitizeSize(
                    prefs[Keys.SEARCH_FILENAME_SIZE_SP] ?: SearchFileNameDisplay.DEFAULT_SIZE_SP,
                ),
                colorArgb = SearchFileNameDisplay.sanitizeColor(
                    prefs[Keys.SEARCH_FILENAME_COLOR] ?: SearchFileNameDisplay.DEFAULT_COLOR_ARGB,
                ),
            )
        }

    suspend fun setSearchFileNameEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SEARCH_FILENAME_ENABLED] = enabled }
    }

    suspend fun setSearchFileNameSizeSp(sizeSp: Int) {
        context.dataStore.edit {
            it[Keys.SEARCH_FILENAME_SIZE_SP] = SearchFileNameDisplay.sanitizeSize(sizeSp)
        }
    }

    suspend fun setSearchFileNameColorArgb(argb: Long) {
        context.dataStore.edit {
            it[Keys.SEARCH_FILENAME_COLOR] = SearchFileNameDisplay.sanitizeColor(argb)
        }
    }

    /** First-run photo viewer tips (pull down to close, OCR selection, zoom). */
    val viewerGuideSeen: Flow<Boolean> =
        context.dataStore.data.map { prefs -> prefs[Keys.VIEWER_GUIDE_SEEN] ?: false }

    suspend fun setViewerGuideSeen(seen: Boolean) {
        context.dataStore.edit { it[Keys.VIEWER_GUIDE_SEEN] = seen }
    }

    /** The originals-album directory name in use, resolved on first compress. */
    val originalsAlbumName: Flow<String> =
        context.dataStore.data.map { prefs ->
            prefs[Keys.ORIGINALS_ALBUM_NAME] ?: OriginalsAlbum.DEFAULT_NAME
        }

    suspend fun originalsAlbumNamePersisted(): String? =
        context.dataStore.data.first()[Keys.ORIGINALS_ALBUM_NAME]

    suspend fun setOriginalsAlbumName(name: String) {
        context.dataStore.edit { it[Keys.ORIGINALS_ALBUM_NAME] = name }
    }

}
