package com.pocketgallery.detection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Stops a running object-index scan from the notification's Stop action. */
class ObjectIndexCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        ObjectIndexWorker.cancel(context.applicationContext)
    }
}
