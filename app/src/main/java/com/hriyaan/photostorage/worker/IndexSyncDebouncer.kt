package com.hriyaan.photostorage.worker

import android.content.Context
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.data.FileLogger

object IndexSyncDebouncer {
    private const val TAG = "IndexSyncDebouncer"

    fun trigger(context: Context) {
        val app = context.applicationContext as PhotoBackupApp
        val prefs = app.prefsStore
        val threshold = prefs.getIndexSyncMinPhotos().coerceAtLeast(1)
        val pending = prefs.getIndexSyncPendingChanges() + 1
        prefs.setIndexSyncPendingChanges(pending)

        if (pending >= threshold) {
            FileLogger.getInstance(context).d(TAG, "trigger | pending=$pending >= threshold=$threshold, scheduling sync")
            IndexSyncScheduler.scheduleDebounced(context)
        } else {
            FileLogger.getInstance(context).d(TAG, "trigger | pending=$pending < threshold=$threshold, deferring to nightly sync")
        }
    }
}
