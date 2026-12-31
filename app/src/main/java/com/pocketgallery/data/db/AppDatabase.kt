package com.pocketgallery.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.pocketgallery.data.db.dao.EmbeddingDao
import com.pocketgallery.data.db.dao.OcrLineDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.dao.PhotoObjectDao
import com.pocketgallery.data.db.dao.SearchDao
import com.pocketgallery.data.db.entity.EmbeddingFailureEntity
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEmbeddingEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.db.entity.PhotoObjectEntity
import com.pocketgallery.data.db.entity.PhotoObjectScanEntity
import com.pocketgallery.data.db.entity.PhotoShapeFeatureEntity
import com.pocketgallery.data.db.entity.SearchDocEntity
import com.pocketgallery.data.db.entity.SearchIndexEntity

/** Schema migrations. v2 adds `ocr_lines.displayRotation` (phase 3). */
object DbMigrations {

    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE ocr_lines ADD COLUMN displayRotation INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE albums ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE photos ADD COLUMN compressedAtMs INTEGER")
            db.execSQL("ALTER TABLE photos ADD COLUMN originalSizeBytes INTEGER")
        }
    }

    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE photos ADD COLUMN originalDateTakenMs INTEGER")
        }
    }

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE photos ADD COLUMN originalRelativePath TEXT")
        }
    }

    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE photos ADD COLUMN originalBackupId INTEGER")
            db.execSQL("ALTER TABLE photos ADD COLUMN originalBackupSizeBytes INTEGER")
            db.execSQL("ALTER TABLE photos ADD COLUMN originalBackupName TEXT")
            db.execSQL("ALTER TABLE photos ADD COLUMN backupOfPhotoId INTEGER")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_backupOfPhotoId ON photos(backupOfPhotoId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_originalBackupId ON photos(originalBackupId)")
        }
    }

    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS photo_embeddings (
                    photoId INTEGER NOT NULL PRIMARY KEY,
                    vector BLOB NOT NULL,
                    dim INTEGER NOT NULL,
                    modelVersion TEXT NOT NULL,
                    indexedAtMs INTEGER NOT NULL,
                    FOREIGN KEY(photoId) REFERENCES photos(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_photo_embeddings_modelVersion ON photo_embeddings(modelVersion)",
            )
        }
    }

    private val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS embedding_failures (
                    photoId INTEGER NOT NULL PRIMARY KEY,
                    message TEXT NOT NULL,
                    attempts INTEGER NOT NULL,
                    lastAttemptMs INTEGER NOT NULL,
                    FOREIGN KEY(photoId) REFERENCES photos(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
        }
    }

    /**
     * F52 schema cleanup: drop the retired albums / album_members / rules
     * tables and recreate `photos` without the archive-only columns
     * (`archived`, `originalRelativePath`). SQLite on Android 12/13 predates
     * `DROP COLUMN`, and recreating also drops the archived index cleanly.
     * `PRAGMA defer_foreign_keys` lets child tables (ocr_lines, search_doc,
     * photo_embeddings, embedding_failures) keep their `photos(id)` FKs while
     * the parent table is replaced inside this transaction.
     */
    private val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("PRAGMA defer_foreign_keys = ON")
            db.execSQL("DROP TABLE IF EXISTS album_members")
            db.execSQL("DROP TABLE IF EXISTS albums")
            db.execSQL("DROP TABLE IF EXISTS rules")
            db.execSQL(
                """
                CREATE TABLE photos_new (
                    id INTEGER NOT NULL,
                    bucketId TEXT NOT NULL,
                    bucketName TEXT NOT NULL,
                    relativePath TEXT NOT NULL,
                    displayName TEXT NOT NULL,
                    mime TEXT NOT NULL,
                    isVideo INTEGER NOT NULL,
                    width INTEGER NOT NULL,
                    height INTEGER NOT NULL,
                    sizeBytes INTEGER NOT NULL,
                    dateTakenMs INTEGER NOT NULL,
                    dateModifiedMs INTEGER NOT NULL,
                    styleTag TEXT NOT NULL,
                    ocrStatus TEXT NOT NULL,
                    compressedAtMs INTEGER,
                    originalSizeBytes INTEGER,
                    originalDateTakenMs INTEGER,
                    originalBackupId INTEGER,
                    originalBackupSizeBytes INTEGER,
                    originalBackupName TEXT,
                    backupOfPhotoId INTEGER,
                    PRIMARY KEY(id)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO photos_new (
                    id, bucketId, bucketName, relativePath, displayName, mime,
                    isVideo, width, height, sizeBytes, dateTakenMs, dateModifiedMs,
                    styleTag, ocrStatus, compressedAtMs, originalSizeBytes,
                    originalDateTakenMs, originalBackupId, originalBackupSizeBytes,
                    originalBackupName, backupOfPhotoId
                )
                SELECT
                    id, bucketId, bucketName, relativePath, displayName, mime,
                    isVideo, width, height, sizeBytes, dateTakenMs, dateModifiedMs,
                    styleTag, ocrStatus, compressedAtMs, originalSizeBytes,
                    originalDateTakenMs, originalBackupId, originalBackupSizeBytes,
                    originalBackupName, backupOfPhotoId
                FROM photos
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE photos")
            db.execSQL("ALTER TABLE photos_new RENAME TO photos")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_bucketId ON photos(bucketId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_dateTakenMs ON photos(dateTakenMs)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_dateModifiedMs ON photos(dateModifiedMs)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_ocrStatus ON photos(ocrStatus)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_backupOfPhotoId ON photos(backupOfPhotoId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_originalBackupId ON photos(originalBackupId)")
        }
    }

    /** v11 drops legacy read-only video rows; the app syncs images only. */
    private val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DELETE FROM photos WHERE isVideo = 1")
        }
    }

    /** v12 adds optional YOLO object detections and per-photo scan status. */
    private val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS photo_objects (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    photoId INTEGER NOT NULL,
                    label TEXT NOT NULL,
                    confidence REAL NOT NULL,
                    x1 REAL NOT NULL,
                    y1 REAL NOT NULL,
                    x2 REAL NOT NULL,
                    y2 REAL NOT NULL,
                    detectorVersion TEXT NOT NULL,
                    FOREIGN KEY(photoId) REFERENCES photos(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photo_objects_photoId ON photo_objects(photoId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_photo_objects_label ON photo_objects(label)")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_photo_objects_detectorVersion ON photo_objects(detectorVersion)",
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS photo_object_scans (
                    photoId INTEGER NOT NULL,
                    detectorVersion TEXT NOT NULL,
                    attempts INTEGER NOT NULL,
                    lastAttemptMs INTEGER NOT NULL,
                    error TEXT,
                    PRIMARY KEY(photoId),
                    FOREIGN KEY(photoId) REFERENCES photos(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
        }
    }


    /**
     * v13 adds source-file version columns + composite index on `photo_embeddings`
     * and introduces the `photo_shape_features` sidecar table for fine-grained
     * visual similarity reranking (F104).
     */
    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE photo_embeddings ADD COLUMN sourceModifiedMs INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "ALTER TABLE photo_embeddings ADD COLUMN sourceSizeBytes INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_photo_embeddings_modelVersion_photoId ON photo_embeddings(modelVersion, photoId)",
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS photo_shape_features (
                    photoId INTEGER NOT NULL PRIMARY KEY,
                    vector BLOB NOT NULL,
                    dim INTEGER NOT NULL,
                    featureVersion TEXT NOT NULL,
                    foregroundConfidence REAL NOT NULL,
                    sourceModifiedMs INTEGER NOT NULL DEFAULT 0,
                    sourceSizeBytes INTEGER NOT NULL DEFAULT 0,
                    indexedAtMs INTEGER NOT NULL,
                    FOREIGN KEY(photoId) REFERENCES photos(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_photo_shape_features_featureVersion_photoId ON photo_shape_features(featureVersion, photoId)",
            )
        }
    }

    /**
     * v14 adds the ROI color/texture sidecar columns (`roi-color-hsv-v1`) to
     * `photo_shape_features` so Find-similar can separate "same frame shape,
     * different texture" from "different frame shape, same texture". Existing
     * rows rebuild via the shape featureVersion mismatch.
     */
    val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE photo_shape_features ADD COLUMN textureVector BLOB")
            db.execSQL(
                "ALTER TABLE photo_shape_features ADD COLUMN textureDim INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    /**
     * v15 adds the ROI CLIP second-pass columns (`roi-clip-v1`) to
     * `photo_shape_features`: for localized-object photos a second embedding
     * of the foreground crop joins the reranking blend. Existing rows rebuild
     * via the shape featureVersion mismatch.
     */
    val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE photo_shape_features ADD COLUMN roiVector BLOB")
            db.execSQL(
                "ALTER TABLE photo_shape_features ADD COLUMN roiDim INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
        MIGRATION_13_14,
        MIGRATION_14_15,
    )
}

/** Schema v15 (ROI CLIP second-pass columns on photo_shape_features). */
@Database(
    entities = [
        PhotoEntity::class,
        OcrLineEntity::class,
        SearchDocEntity::class,
        SearchIndexEntity::class,
        PhotoEmbeddingEntity::class,
        EmbeddingFailureEntity::class,
        PhotoObjectEntity::class,
        PhotoObjectScanEntity::class,
        PhotoShapeFeatureEntity::class,
    ],
    version = 15,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun photoDao(): PhotoDao
    abstract fun ocrLineDao(): OcrLineDao
    abstract fun searchDao(): SearchDao
    abstract fun embeddingDao(): EmbeddingDao
    abstract fun photoObjectDao(): PhotoObjectDao
}
