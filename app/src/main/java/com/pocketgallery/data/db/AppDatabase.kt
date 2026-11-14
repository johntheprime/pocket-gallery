package com.pocketgallery.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.pocketgallery.data.db.dao.AlbumDao
import com.pocketgallery.data.db.dao.OcrLineDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.dao.RuleDao
import com.pocketgallery.data.db.dao.SearchDao
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.AlbumMemberEntity
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.db.entity.RuleEntity
import com.pocketgallery.data.db.entity.SearchDocEntity
import com.pocketgallery.data.db.entity.SearchIndexEntity

/** Schema v1 (docs/PLAN.md phase 1). Search UI itself arrives in phase 5. */
@Database(
    entities = [
        PhotoEntity::class,
        AlbumEntity::class,
        AlbumMemberEntity::class,
        OcrLineEntity::class,
        RuleEntity::class,
        SearchDocEntity::class,
        SearchIndexEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun photoDao(): PhotoDao
    abstract fun albumDao(): AlbumDao
    abstract fun ocrLineDao(): OcrLineDao
    abstract fun ruleDao(): RuleDao
    abstract fun searchDao(): SearchDao
}
