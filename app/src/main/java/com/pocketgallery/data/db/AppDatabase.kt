package com.pocketgallery.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.pocketgallery.data.db.dao.AlbumDao
import com.pocketgallery.data.db.dao.EmbeddingDao
import com.pocketgallery.data.db.dao.OcrLineDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.dao.RuleDao
import com.pocketgallery.data.db.dao.SearchDao
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.AlbumMemberEntity
import com.pocketgallery.data.db.entity.EmbeddingFailureEntity
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEmbeddingEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.db.entity.RuleEntity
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

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
    )
}

/** Schema v9 (v8 = photo_embeddings, v9 = parked embedding failures). */
@Database(
    entities = [
        PhotoEntity::class,
        AlbumEntity::class,
        AlbumMemberEntity::class,
        OcrLineEntity::class,
        RuleEntity::class,
        SearchDocEntity::class,
        SearchIndexEntity::class,
        PhotoEmbeddingEntity::class,
        EmbeddingFailureEntity::class,
    ],
    version = 9,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun photoDao(): PhotoDao
    abstract fun albumDao(): AlbumDao
    abstract fun ocrLineDao(): OcrLineDao
    abstract fun ruleDao(): RuleDao
    abstract fun searchDao(): SearchDao
    abstract fun embeddingDao(): EmbeddingDao
}
