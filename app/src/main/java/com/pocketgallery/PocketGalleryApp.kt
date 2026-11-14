package com.pocketgallery

import android.app.Application

class PocketGalleryApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Phase 1+: reseed the MediaStore indexer, schedule backup purge, etc.
    }
}
