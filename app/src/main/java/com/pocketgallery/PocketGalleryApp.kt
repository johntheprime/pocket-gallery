package com.pocketgallery

import android.app.Application
import android.content.Context
import com.pocketgallery.data.GalleryRepository
import com.pocketgallery.data.db.AppDatabase
import com.pocketgallery.data.settings.SettingsStore
import androidx.room.Room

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
            .build()
    }

    val settings: SettingsStore by lazy { SettingsStore(appContext) }

    val repository: GalleryRepository by lazy { GalleryRepository(appContext, db, settings) }
}

class PocketGalleryApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Container.init(this)
        // Indexing is triggered by the UI (phase 2 sync button), never on
        // startup without the user's media permission granted.
    }
}
