package com.photostorage.tester

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class InjectionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        TesterNotificationManager.ensureChannel(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val notification = TesterNotificationManager.build(
            context = this,
            title = getString(R.string.app_name),
            text = getString(R.string.notification_preparing)
        )
        startForeground(TesterNotificationManager.NOTIFICATION_ID, notification)

        scope.launch(Dispatchers.IO) {
            val tag = intent.getStringExtra("tag")
            var reportPath: String? = null
            var success = false
            var error: String? = null

            try {
                when (action) {
                    ACTION_INJECT_PHOTOS -> {
                        val config = parseInjectConfig(intent)
                        val result = MediaInjector(this@InjectionService).inject(config)
                        success = result.success
                        error = result.error
                        result.report?.let { report ->
                            val externalFile = getExternalFilesDir(null)?.let {
                                File(it, "reports/${report.tag}.json")
                            }
                            reportPath = externalFile?.absolutePath
                        }
                    }

                    ACTION_DELETE_BY_TAG -> {
                        if (tag != null) {
                            val count = MediaInjector(this@InjectionService).deleteByTag(tag)
                            success = true
                            error = null
                            Log.i(TAG, "DELETED_BY_TAG tag=$tag count=$count")
                        } else {
                            error = "Missing tag extra"
                        }
                    }

                    ACTION_WIPE_ALL_TEST_MEDIA -> {
                        val count = MediaInjector(this@InjectionService).wipeAllTestMedia()
                        success = true
                        error = null
                        Log.i(TAG, "WIPED_ALL_TEST_MEDIA count=$count")
                    }

                    ACTION_REPORT_INJECTED -> {
                        if (tag != null) {
                            val report = MediaInjector(this@InjectionService).rebuildReport(tag)
                            success = report != null
                            error = if (report == null) "No injected media found for tag $tag" else null
                            val externalFile = getExternalFilesDir(null)?.let {
                                File(it, "reports/$tag.json")
                            }
                            reportPath = externalFile?.absolutePath
                        } else {
                            error = "Missing tag extra"
                        }
                    }
                }
            } catch (e: Throwable) {
                success = false
                error = e.message ?: e.toString()
                Log.e(TAG, "Service action failed: $action", e)
            }

            Log.i(TAG, "INJECTION_COMPLETE tag=$tag report=$reportPath success=$success ${error ?: ""}")

            val broadcast = Intent(ACTION_INJECTION_COMPLETE).apply {
                setPackage(packageName)
                putExtra("tag", tag)
                putExtra("reportPath", reportPath)
                putExtra("success", success)
                error?.let { putExtra("error", it) }
            }
            sendBroadcast(broadcast)

            val doneNotification = TesterNotificationManager.build(
                context = this@InjectionService,
                title = getString(R.string.app_name),
                text = if (success) "Completed${tag?.let { " ($it)" } ?: ""}" else "Failed: $error"
            )
            startForeground(TesterNotificationManager.NOTIFICATION_ID, doneNotification)

            stopSelf(startId)
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun parseInjectConfig(intent: Intent): InjectionConfig {
        val tag = intent.getStringExtra("tag")
            ?: throw IllegalArgumentException("Missing required extra: tag")
        val typeString = intent.getStringExtra("type") ?: "both"
        val type = when (typeString.lowercase()) {
            "photo" -> InjectionConfig.Type.PHOTO
            "video" -> InjectionConfig.Type.VIDEO
            else -> InjectionConfig.Type.BOTH
        }
        val unique = if (intent.hasExtra("unique")) {
            intent.getBooleanExtra("unique", true)
        } else {
            true
        }

        return InjectionConfig(
            tag = tag,
            count = intent.getIntExtra("count", 1),
            type = type,
            unique = unique,
            refBucket = intent.getStringExtra("refBucket") ?: DEFAULT_REF_BUCKET,
            prefix = intent.getStringExtra("prefix"),
            seed = if (intent.hasExtra("seed")) intent.getIntExtra("seed", 0) else null,
            b2KeyId = intent.getStringExtra("b2KeyId") ?: DEFAULT_KEY_ID,
            b2AppKey = intent.getStringExtra("b2AppKey") ?: DEFAULT_APP_KEY,
            b2Region = intent.getStringExtra("b2Region") ?: DEFAULT_REGION
        )
    }

    companion object {
        const val ACTION_INJECT_PHOTOS = "com.photostorage.tester.INJECT_PHOTOS"
        const val ACTION_DELETE_BY_TAG = "com.photostorage.tester.DELETE_BY_TAG"
        const val ACTION_WIPE_ALL_TEST_MEDIA = "com.photostorage.tester.WIPE_ALL_TEST_MEDIA"
        const val ACTION_REPORT_INJECTED = "com.photostorage.tester.REPORT_INJECTED"
        const val ACTION_INJECTION_COMPLETE = "com.photostorage.tester.INJECTION_COMPLETE"

        private const val TAG = "PhotoStorageTester"

        const val DEFAULT_KEY_ID = "0046d07a497f39b0000000002"
        const val DEFAULT_APP_KEY = "K004BFJ3Cm8WO/Jbij9ow8dF39Y6I5M"
        const val DEFAULT_REGION = "us-west-004"
        const val DEFAULT_REF_BUCKET = "refImages0307"
    }
}
