package com.pocketgallery

import android.app.Application
import android.content.Context
import com.pocketgallery.data.GalleryRepository
import com.pocketgallery.data.compress.Compressor
import com.pocketgallery.data.compress.OriginalsRepository
import com.pocketgallery.data.db.AppDatabase
import com.pocketgallery.data.db.DbMigrations
import com.pocketgallery.data.embedding.EmbeddingEngine
import com.pocketgallery.data.embedding.EmbeddingPipeline
import com.pocketgallery.data.embedding.OnnxEmbeddingEngine
import com.pocketgallery.data.ocr.MlKitOcrEngine
import com.pocketgallery.data.ocr.OcrEngine
import com.pocketgallery.data.ocr.OcrPipeline
import com.pocketgallery.data.rules.AutoCompressScheduler
import com.pocketgallery.data.rules.RuleRunner
import com.pocketgallery.data.search.SearchDocWriter
import com.pocketgallery.data.settings.SettingsStore
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual service locator (no DI framework, mirroring earlier Android template).
 * Initialized once from [PocketGalleryApp]; tests can swap `reset` + init.
 */
object Container {
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    val db: AppDatabase by lazy {
        Room.databaseBuilder(appContext, AppDatabase::class.java, "pocketgallery.db")
            .addMigrations(*DbMigrations.ALL)
            .build()
    }

    val settings: SettingsStore by lazy { SettingsStore(appContext) }

    val repository: GalleryRepository by lazy {
        GalleryRepository(appContext, db, settings, embeddingEngine)
    }

    /** OCR engine #1 (bundled ML Kit Chinese); phase 5 may add engines. */
    val ocrEngine: OcrEngine by lazy { MlKitOcrEngine(appContext) }

    val ocrPipeline: OcrPipeline by lazy {
        OcrPipeline(
            appContext,
            ocrEngine,
            db.photoDao(),
            db.ocrLineDao(),
            SearchDocWriter(db.photoDao(), db.albumDao(), db.searchDao()),
            engineFactory = { MlKitOcrEngine(appContext) },
        )
    }

    /** Offline CLIP embedding engine (semantic similar + natural-language search). */
    val embeddingEngine: EmbeddingEngine by lazy { OnnxEmbeddingEngine(appContext) }

    val embeddingPipeline: EmbeddingPipeline by lazy {
        EmbeddingPipeline(
            appContext,
            embeddingEngine,
            db.photoDao(),
            db.embeddingDao(),
            settings,
            engineFactory = { OnnxEmbeddingEngine(appContext) },
        )
    }

    val originals: OriginalsRepository by lazy {
        OriginalsRepository(appContext, db.photoDao(), db.albumDao(), settings)
    }

    val compressor: Compressor by lazy { Compressor(appContext, db.photoDao(), originals) }

    val ruleRunner: RuleRunner by lazy {
        RuleRunner(
            appContext,
            db.ocrLineDao(),
            ocrPipeline,
            compressor,
            object : RuleRunner.AlbumOps {
                override suspend fun membershipMap(): Map<Long, Set<Long>> =
                    repository.albumMembershipMap()

                override suspend fun addToAlbum(albumId: Long, photoId: Long): Boolean =
                    repository.addToAlbum(albumId, listOf(photoId))

                override suspend fun setArchived(photoId: Long, archived: Boolean): Boolean =
                    repository.setArchived(listOf(photoId), archived).updated > 0
            },
        )
    }
}

class PocketGalleryApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        Container.init(this)
        // Re-apply the periodic compression schedule on every launch: it
        // survives process death but the interval may have changed.
        appScope.launch { AutoCompressScheduler.apply(this@PocketGalleryApp) }
        // Originals published before 0.19.1 picked up MediaStore's publish
        // time as their date on the first sync; restore the capture date from
        // the linked compressed photo. Room-only, no media permission needed.
        appScope.launch { Container.originals.repairDates() }
        // Indexing is triggered by the UI (phase 2 sync button), never on
        // startup without the user's media permission granted.
    }
}
