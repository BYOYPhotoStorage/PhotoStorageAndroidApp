package com.hriyaan.photostorage.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.b2.S3ClientFactory
import com.hriyaan.photostorage.b2.S3Config
import com.hriyaan.photostorage.b2.S3KeyBuilder
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.FileLogger
import com.hriyaan.photostorage.data.MediaStorePhoto
import com.hriyaan.photostorage.data.PrefsStore
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadRecord
import com.hriyaan.photostorage.dedup.DuplicateDetector
import com.hriyaan.photostorage.gallery.GalleryRepository
import com.hriyaan.photostorage.index.IndexShardManager
import com.hriyaan.photostorage.media.MediaItem
import com.hriyaan.photostorage.media.MediaStoreScanner
import com.hriyaan.photostorage.media.MediaType
import com.hriyaan.photostorage.notification.UploadNotificationManager
import com.hriyaan.photostorage.thumbnail.ThumbnailGen
import com.hriyaan.photostorage.worker.IndexSyncDebouncer
import com.hriyaan.photostorage.worker.LocalDeletionSyncHelper
import com.hriyaan.photostorage.worker.MetadataSyncDebouncer
import com.hriyaan.photostorage.worker.RestoreDetectionHelper
import com.hriyaan.photostorage.worker.UploadModeGate
import com.hriyaan.photostorage.worker.UploadWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class UploadForegroundService : Service() {

    private val app: PhotoBackupApp get() = application as PhotoBackupApp

    private lateinit var indexShardManager: IndexShardManager
    private lateinit var uploadDao: UploadDao
    private lateinit var prefsStore: PrefsStore
    private lateinit var notificationManager: UploadNotificationManager
    private lateinit var duplicateDetector: DuplicateDetector
    private lateinit var galleryRepository: GalleryRepository
    private lateinit var scanner: MediaStoreScanner
    private var uploadWorker: UploadWorker? = null
    private var s3Uploader: S3Uploader? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private val processLock = Mutex()
    private var isProcessing = false

    private val connectivityManager by lazy {
        getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            onNetworkMaybeReady()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            onNetworkMaybeReady()
        }

        override fun onLost(network: Network) {
            handler.removeCallbacks(networkTriggerRunnable)
        }
    }

    private val networkTriggerRunnable = Runnable {
        triggerWorkerIfNetworkSuitable()
    }

    private val debounceRunnable = Runnable {
        scope.launch(Dispatchers.IO) {
            handleMediaChange()
        }
    }

    private val delayedSyncRunnable = Runnable {
        scope.launch(Dispatchers.IO) {
            handleMediaChange()
        }
    }

    private val imageObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleDebouncedScan()
        }
    }

    private var videoObserver: ContentObserver? = null

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_VIDEOS_ENABLED) {
            if (prefsStore.getVideosEnabled()) registerVideoObserver()
            else unregisterVideoObserver()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val logger = FileLogger.getInstance(this)
        logger.i(TAG, "onCreate | thread=${Thread.currentThread().name}")

        val tempPrefs = (application as PhotoBackupApp).prefsStore
        if (!tempPrefs.isAutoUploadEnabled()) {
            logger.i(TAG, "onCreate: autoUpload disabled, stopping self")
            stopSelf()
            return
        }

        val app = application as PhotoBackupApp
        indexShardManager = app.indexShardManager
        uploadDao = UploadDao(indexShardManager)
        prefsStore = app.prefsStore
        notificationManager = UploadNotificationManager(this)
        duplicateDetector = DuplicateDetector(this, uploadDao)
        galleryRepository = app.galleryRepository
        scanner = MediaStoreScanner(this)

        val autoUpload = prefsStore.isAutoUploadEnabled()
        val lastScan = prefsStore.getLastScanTimestamp()
        val pendingCount = uploadDao.getPendingQueue().size
        logger.i(TAG, "onCreate | autoUpload=$autoUpload lastScan=$lastScan pending=$pendingCount")

        val creds = prefsStore.getCredentials()
        if (creds != null) {
            try {
                val config = S3Config.forBucket(creds.bucketName)
                val client = S3ClientFactory.create(creds, config)
                val uploader = S3Uploader(client, creds.bucketName)
                s3Uploader = uploader
                uploadWorker = UploadWorker(
                    this,
                    indexShardManager,
                    uploader,
                    ThumbnailGen(this),
                    notificationManager
                )
                logger.i(TAG, "uploadWorker initialized | bucket=${creds.bucketName}")
            } catch (e: Exception) {
                logger.e(TAG, "onCreate failed to initialize uploadWorker", e)
                stopSelf()
                return
            }
        } else {
            logger.w(TAG, "onCreate: no credentials, uploadWorker not initialized")
        }

        notificationManager.ensureChannels()

        try {
            val notification = notificationManager.buildForegroundNotification(pendingCount)
            startForeground(UploadNotificationManager.ID_FOREGROUND, notification)
            logger.i(TAG, "startForeground called")
        } catch (e: Exception) {
            logger.e(TAG, "onCreate startForeground failed", e)
            stopSelf()
            return
        }

        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
            logger.i(TAG, "networkCallback registered")
        } catch (e: Exception) {
            logger.e(TAG, "failed to register networkCallback", e)
        }

        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            imageObserver
        )
        logger.i(TAG, "imageObserver registered")
        if (prefsStore.getVideosEnabled()) {
            registerVideoObserver()
            logger.i(TAG, "videoObserver registered")
        }
        prefsStore.registerOnChangedListener(prefsListener)

        if (lastScan == 0L) {
            logger.i(TAG, "lastScan is 0, running full handleMediaChange")
            scope.launch(Dispatchers.IO) {
                handleMediaChange()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val logger = FileLogger.getInstance(this)
        val action = intent?.action
        logger.i(TAG, "onStartCommand | action=$action startId=$startId")
        if (action == ACTION_PROCESS_QUEUE) {
            triggerWorker()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        FileLogger.getInstance(this).i(TAG, "onDestroy | unregistering observers")
        if (::prefsStore.isInitialized) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            contentResolver.unregisterContentObserver(imageObserver)
            unregisterVideoObserver()
            prefsStore.unregisterOnChangedListener(prefsListener)
            handler.removeCallbacksAndMessages(null)
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerVideoObserver() {
        if (videoObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scheduleDebouncedScan()
            }
        }
        contentResolver.registerContentObserver(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            true,
            observer
        )
        videoObserver = observer
    }

    private fun unregisterVideoObserver() {
        videoObserver?.let { contentResolver.unregisterContentObserver(it) }
        videoObserver = null
    }

    private fun scheduleDebouncedScan() {
        FileLogger.getInstance(this).i(TAG, "scheduleDebouncedScan | debounce=${DEBOUNCE_MS}ms")
        handler.removeCallbacks(debounceRunnable)
        handler.postDelayed(debounceRunnable, DEBOUNCE_MS)
    }

    private suspend fun handleMediaChange() {
        val logger = FileLogger.getInstance(this)
        indexShardManager.loadAllArchives()
        val lastScan = prefsStore.getLastScanTimestamp()
        val sinceArg = lastScan.takeIf { it > 0L }
        val selectedBuckets = prefsStore.getEffectiveBucketIds()
        val firstBackupSince = prefsStore.getFirstBackupSince()
        logger.i(TAG, "handleMediaChange start | lastScan=$lastScan sinceArg=$sinceArg bucketCount=${selectedBuckets.size} firstBackupSince=$firstBackupSince")

        val items = scanner.scanImages(sinceArg, bucketIds = selectedBuckets) +
            scanner.scanVideos(sinceArg, bucketIds = selectedBuckets)
        logger.i(TAG, "scan complete | items=${items.size}")

        var newestTimestamp = lastScan
        var enqueued = 0
        var duplicates = 0
        var outOfScope = 0
        for (item in items) {
            if (firstBackupSince > 0 && item.dateTaken < firstBackupSince) {
                logger.i(TAG, "handleMediaChange skip outOfScope | filename=${item.filename} dateTaken=${item.dateTaken}")
                outOfScope++
                continue
            }
            val dupResult = duplicateDetector.isDuplicate(item.toMediaStorePhoto())
            if (dupResult is com.hriyaan.photostorage.dedup.DuplicateResult.Duplicate) {
                logger.i(TAG, "handleMediaChange skip duplicate | filename=${item.filename} reason=${dupResult.reason}")
                duplicates++
                continue
            }

            val photoPath = S3KeyBuilder.photoKey(item.filename, item.dateTaken)
            val thumbPath = S3KeyBuilder.thumbnailKey(item.filename, item.dateTaken)

            uploadDao.insert(
                UploadRecord(
                    localUri = item.uri.toString(),
                    filename = item.filename,
                    size = item.size,
                    dateTaken = item.dateTaken,
                    photoB2Path = photoPath,
                    thumbnailB2Path = thumbPath,
                    status = UploadDao.STATUS_PENDING,
                    uploadedAt = null,
                    mediaType = item.mediaType.toDbValue(),
                    bucketId = item.bucketId
                )
            )
            enqueued++
            logger.i(TAG, "handleMediaChange enqueue | filename=${item.filename} size=${item.size} type=${item.mediaType} bucket=${item.bucketId}")

            if (item.dateTaken > newestTimestamp) {
                newestTimestamp = item.dateTaken
            }
        }

        if (items.isEmpty()) {
            prefsStore.setLastScanTimestamp(System.currentTimeMillis())
        } else {
            prefsStore.setLastScanTimestamp(newestTimestamp)
            galleryRepository.invalidate()
            IndexSyncDebouncer.trigger(this)
        }
        logger.i(TAG, "handleMediaChange end | enqueued=$enqueued duplicates=$duplicates outOfScope=$outOfScope newLastScan=$newestTimestamp")

        val s3Uploader = this.s3Uploader
        if (s3Uploader != null) {
            try {
                val stats = LocalDeletionSyncHelper.sync(this, prefsStore, indexShardManager, app.metadataDatabase.deletedPhotoDao, s3Uploader)
                logger.i(TAG, "localDeletionSync | checked=${stats.checked} cloudDeleted=${stats.cloudDeleted}")
                if (stats.cloudDeleted > 0) {
                    IndexSyncDebouncer.trigger(this)
                    MetadataSyncDebouncer.trigger(this)
                    handler.removeCallbacks(delayedSyncRunnable)
                    handler.postDelayed(delayedSyncRunnable, DELAYED_SYNC_MS)
                    logger.i(TAG, "localDeletionSync scheduled re-check | delay=${DELAYED_SYNC_MS}ms")
                }
            } catch (e: Exception) {
                logger.e(TAG, "localDeletionSync failed", e)
            }
        }

        val restoredCount = RestoreDetectionHelper.checkRestored(this, indexShardManager, app.metadataDatabase.deletedPhotoDao, logger)
        if (restoredCount > 0) {
            logger.i(TAG, "handleMediaChange restored | count=$restoredCount")
            galleryRepository.invalidate()
            IndexSyncDebouncer.trigger(this)
        }

        triggerWorker()
    }

    private fun MediaItem.toMediaStorePhoto(): MediaStorePhoto = MediaStorePhoto(
        id = 0L,
        uri = uri,
        filename = filename,
        size = size,
        dateTakenMs = dateTaken
    )

    private fun triggerWorker() {
        val worker = uploadWorker ?: run {
            FileLogger.getInstance(this).w(TAG, "triggerWorker: uploadWorker is null")
            return
        }
        FileLogger.getInstance(this).i(TAG, "triggerWorker | isProcessing=$isProcessing")
        scope.launch(Dispatchers.IO) {
            processLock.withLock {
                if (isProcessing) {
                    FileLogger.getInstance(this@UploadForegroundService).d(TAG, "triggerWorker skipped | already processing")
                    return@withLock
                }
                isProcessing = true
                try {
                    worker.processQueue()
                } finally {
                    isProcessing = false
                }
            }
        }
    }

    private fun onNetworkMaybeReady() {
        handler.removeCallbacks(networkTriggerRunnable)
        handler.postDelayed(networkTriggerRunnable, NETWORK_TRIGGER_DEBOUNCE_MS)
    }

    private fun triggerWorkerIfNetworkSuitable() {
        val logger = FileLogger.getInstance(this)
        val gate = UploadModeGate(this, prefsStore)
        if (gate.decide() !is UploadModeGate.Decision.UploadNow) {
            logger.d(TAG, "triggerWorkerIfNetworkSuitable | network not suitable for upload")
            return
        }
        logger.i(TAG, "triggerWorkerIfNetworkSuitable | network became suitable, triggering queue")
        triggerWorker()
    }

    companion object {
        private const val TAG = "UploadForegroundService"
        private const val DEBOUNCE_MS = 3000L
        private const val DELAYED_SYNC_MS = 10000L
        private const val NETWORK_TRIGGER_DEBOUNCE_MS = 1500L
        private const val KEY_VIDEOS_ENABLED = "videos_enabled"

        fun start(context: Context) {
            FileLogger.getInstance(context).i(TAG, "start requested")
            ContextCompat.startForegroundService(
                context,
                Intent(context, UploadForegroundService::class.java)
            )
        }

        fun processQueueNow(context: Context) {
            FileLogger.getInstance(context).i(TAG, "processQueueNow requested")
            ContextCompat.startForegroundService(
                context,
                Intent(context, UploadForegroundService::class.java).setAction(ACTION_PROCESS_QUEUE)
            )
        }

        fun stop(context: Context) {
            FileLogger.getInstance(context).i(TAG, "stop requested")
            context.stopService(Intent(context, UploadForegroundService::class.java))
        }

        private const val ACTION_PROCESS_QUEUE = "com.hriyaan.photostorage.action.PROCESS_QUEUE"
    }
}
