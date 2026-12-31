package com.pocketgallery

import android.app.Application
import android.content.Context
import com.pocketgallery.data.GalleryRepository
import com.pocketgallery.data.compress.Compressor
import com.pocketgallery.data.compress.OriginalsRepository
import com.pocketgallery.data.db.AppDatabase
import com.pocketgallery.data.db.DbMigrations
import com.pocketgallery.data.detection.ObjectDetectionPipeline
import com.pocketgallery.data.detection.YoloDetector
import com.pocketgallery.data.embedding.EmbeddingConcurrency
import com.pocketgallery.data.embedding.EmbeddingEngine
import com.pocketgallery.data.embedding.EmbeddingPipeline
import com.pocketgallery.data.embedding.OnnxEmbeddingEngine
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrEngines
import com.pocketgallery.data.ocr.OcrPipeline
import com.pocketgallery.data.search.SearchDocWriter
import com.pocketgallery.data.settings.SettingsStore
import com.pocketgallery.data.thermal.DeviceThermal
import com.pocketgallery.data.thermal.ThermalGovernor
import com.pocketgallery.data.thermal.ThermalPolicy
import androidx.room.Room
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Manual service locator (no DI framework).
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

    /** User-chosen portrait/landscape lock (synchronous read for onCreate). */
    val orientation: com.pocketgallery.data.settings.OrientationStore by lazy {
        com.pocketgallery.data.settings.OrientationStore(appContext)
    }

    /** Shared thermal governor: cools OCR/indexing/compression under heat. */
    val thermal: ThermalGovernor by lazy { DeviceThermal.governor(appContext) }

    val repository: GalleryRepository by lazy {
        GalleryRepository(appContext, db, settings, embeddingEngine)
    }

    /**
     * Builds an OCR pipeline for [engineChoice], or the user's default engine
     * when null. Automatic scans use the default; manual OCR can pass one
     * chosen engine for that photo/selection/re-run without changing the
     * default. MIUI is resolved to PaddleOCR on unsupported devices.
     */
    suspend fun createOcrPipeline(engineChoice: OcrEngineChoice? = null): OcrPipeline {
        val choice = OcrEngines.resolve(
            appContext,
            engineChoice ?: settings.ocrEngineOnce(),
        )
        val factory = { OcrEngines.create(appContext, choice) }
        return OcrPipeline(
            appContext,
            factory(),
            db.photoDao(),
            db.ocrLineDao(),
            SearchDocWriter(db.photoDao(), db.searchDao()),
            engineFactory = factory,
            syncGeneration = { settings.syncGeneration.first() },
            thermal = thermal,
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
            engineFactory = {
                OnnxEmbeddingEngine(
                    appContext,
                    intraOpThreads = EmbeddingConcurrency.SCAN_INTRA_OP_THREADS,
                )
            },
            thermal = thermal.withPolicy(ThermalPolicy::batchBudget),
        )
    }

    /** Optional YOLO detector + background object index (only when imported). */
    val yoloDetector: YoloDetector by lazy { YoloDetector(appContext) }

    val objectPipeline: ObjectDetectionPipeline by lazy {
        ObjectDetectionPipeline(
            appContext,
            yoloDetector,
            db.photoDao(),
            db.photoObjectDao(),
            settings,
            thermal = thermal,
        )
    }

    val originals: OriginalsRepository by lazy {
        OriginalsRepository(appContext, db.photoDao(), settings)
    }

    val compressor: Compressor by lazy { Compressor(appContext, db.photoDao(), originals) }

}

class PocketGalleryApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        Container.init(this)
        // Retire the pre-F49 periodic compression schedule: cancel any work
        // enqueued by older builds under its legacy unique names.
        appScope.launch {
            val wm = WorkManager.getInstance(this@PocketGalleryApp)
            wm.cancelUniqueWork("auto-compress")
            wm.cancelUniqueWork("auto-compress-now")
        }
        // Originals published before 0.19.1 picked up MediaStore's publish
        // time as their date on the first sync; restore the capture date from
        // the linked compressed photo. Room-only, no media permission needed.
        appScope.launch { Container.originals.repairDates() }
        // Clear OCR rows left RUNNING by a killed process / stuck scan.
        appScope.launch { com.pocketgallery.ocr.OcrRecovery.recoverIfIdle(this@PocketGalleryApp) }
        // Indexing is triggered by the UI (phase 2 sync button), never on
        // startup without the user's media permission granted.
    }
}
