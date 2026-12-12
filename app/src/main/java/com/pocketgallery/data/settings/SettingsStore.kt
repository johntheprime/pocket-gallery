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
import com.pocketgallery.data.media.ArchiveAlbum
import com.pocketgallery.data.media.OriginalsAlbum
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
)

/** Background automation (round 10): auto OCR + scheduled rule-based compression. */
data class AutomationSettings(
    /** Start the OCR scan automatically after indexing (cancellable from the top bar). */
    val autoOcr: Boolean = true,
    /** Start semantic image indexing automatically after indexing (cancellable). */
    val autoEmbedIndex: Boolean = true,
    /** Run matching COMPRESS rules on a schedule (never destructive actions). */
    val autoCompress: Boolean = false,
    /** How often the scheduled compression runs. */
    val autoCompressIntervalDays: Int = 1,
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val BLOCKLIST = stringSetPreferencesKey("blocklist_folders")
        val INDEX_MAX_ID = longPreferencesKey("index_max_id")
        val INDEX_MAX_MODIFIED = longPreferencesKey("index_max_modified_sec")
        val COMPRESS_TARGET_KB = intPreferencesKey("compress_target_kb")
        val PENDING_OCR_TOTAL = longPreferencesKey("pending_ocr_scan_total")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val AUTO_OCR = booleanPreferencesKey("auto_ocr")
        val AUTO_EMBED_INDEX = booleanPreferencesKey("auto_embed_index")
        val AUTO_COMPRESS = booleanPreferencesKey("auto_compress")
        val AUTO_COMPRESS_DAYS = intPreferencesKey("auto_compress_interval_days")
        val ARCHIVE_ALBUM_NAME = stringPreferencesKey("archive_album_name")
        val ORIGINALS_ALBUM_NAME = stringPreferencesKey("originals_album_name")
        val VIEWER_ACTION_ORDER = stringPreferencesKey("viewer_action_order")
        val SIMILAR_MIN_SCORE_PERCENT = intPreferencesKey("similar_min_score_percent")
        val EMBEDDING_INDEX_FINGERPRINT = stringPreferencesKey("embedding_index_fingerprint")
        val SEARCH_HISTORY = stringPreferencesKey("search_history")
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
            )
        }

    suspend fun setCompressionTargetKb(kb: Int) {
        context.dataStore.edit { it[Keys.COMPRESS_TARGET_KB] = kb.coerceAtLeast(20) }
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

    /** Gallery grid density (columns per row): 3, 4, 8 or 16. */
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
                autoOcr = prefs[Keys.AUTO_OCR] ?: true,
                autoEmbedIndex = prefs[Keys.AUTO_EMBED_INDEX] ?: true,
                autoCompress = prefs[Keys.AUTO_COMPRESS] ?: false,
                autoCompressIntervalDays =
                    (prefs[Keys.AUTO_COMPRESS_DAYS] ?: 1).coerceIn(1, 30),
            )
        }

    suspend fun automationOnce(): AutomationSettings = automation.first()

    suspend fun setAutoOcr(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_OCR] = enabled }
    }

    suspend fun setAutoEmbedIndex(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_EMBED_INDEX] = enabled }
    }

    suspend fun setAutoCompress(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_COMPRESS] = enabled }
    }

    suspend fun setAutoCompressIntervalDays(days: Int) {
        context.dataStore.edit { it[Keys.AUTO_COMPRESS_DAYS] = days.coerceIn(1, 30) }
    }

    /** Default minimum similarity score (%) for "Find similar" results. */
    val similarMinScorePercent: Flow<Int> =
        context.dataStore.data.map { prefs ->
            (prefs[Keys.SIMILAR_MIN_SCORE_PERCENT] ?: 78).coerceIn(50, 99)
        }

    suspend fun setSimilarMinScorePercent(percent: Int) {
        context.dataStore.edit { it[Keys.SIMILAR_MIN_SCORE_PERCENT] = percent.coerceIn(50, 99) }
    }

    /** Recipe label the semantic index was built with (model version + fingerprint). */
    suspend fun embeddingIndexFingerprintOnce(): String? =
        context.dataStore.data.first()[Keys.EMBEDDING_INDEX_FINGERPRINT]

    suspend fun setEmbeddingIndexFingerprint(fingerprint: String) {
        context.dataStore.edit { it[Keys.EMBEDDING_INDEX_FINGERPRINT] = fingerprint }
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

    /** The archive album directory name in use ("archived" or "pg-archived"). */
    val archiveAlbumName: Flow<String> =
        context.dataStore.data.map { prefs ->
            prefs[Keys.ARCHIVE_ALBUM_NAME] ?: ArchiveAlbum.DEFAULT_ARCHIVE_ALBUM
        }

    suspend fun archiveAlbumNamePersisted(): String? =
        context.dataStore.data.first()[Keys.ARCHIVE_ALBUM_NAME]

    suspend fun setArchiveAlbumName(name: String) {
        context.dataStore.edit { it[Keys.ARCHIVE_ALBUM_NAME] = name }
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

    /** Order of the viewer's bottom buttons; unknown/duplicate ids are ignored. */
    val viewerActionOrder: Flow<List<ViewerAction>> =
        context.dataStore.data.map { prefs ->
            ViewerAction.sanitize(prefs[Keys.VIEWER_ACTION_ORDER]?.split(',') ?: emptyList())
        }

    suspend fun setViewerActionOrder(order: List<ViewerAction>) {
        val ids = ViewerAction.sanitize(order.map { it.id }).joinToString(",") { it.id }
        context.dataStore.edit { it[Keys.VIEWER_ACTION_ORDER] = ids }
    }
}
