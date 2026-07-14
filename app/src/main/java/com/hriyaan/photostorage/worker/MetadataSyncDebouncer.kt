package com.hriyaan.photostorage.worker

import android.content.Context
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.data.FileLogger

object MetadataSyncDebouncer {
    private const val TAG = "MetadataSyncDebouncer"

    fun trigger(context: Context) {
        val app = context.applicationContext as PhotoBackupApp
        val prefs = app.prefsStore
        val pending = prefs.getMetadataSyncPendingChanges() + 1
        prefs.setMetadataSyncPendingChanges(pending)
        FileLogger.getInstance(context).d(TAG, "trigger | pending=$pending, scheduling debounced metadata sync")
        MetadataSyncScheduler.scheduleDebounced(context)
    }
}
