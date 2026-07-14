package com.hriyaan.photostorage

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.hriyaan.photostorage.b2.S3ClientFactory
import com.hriyaan.photostorage.b2.S3Config
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.MetadataDatabase
import com.hriyaan.photostorage.data.PrefsStore
import com.hriyaan.photostorage.data.ShareLinkDao
import com.hriyaan.photostorage.gallery.DeletionEngine
import com.hriyaan.photostorage.gallery.GalleryRepository
import com.hriyaan.photostorage.gallery.MediaStoreDeleteLauncher
import com.hriyaan.photostorage.index.IndexShardManager
import com.hriyaan.photostorage.notification.UploadNotificationManager
import com.hriyaan.photostorage.recovery.IndexRecoveryService
import com.hriyaan.photostorage.share.ShareGalleryHtmlGenerator
import com.hriyaan.photostorage.share.ShareGalleryService
import com.hriyaan.photostorage.share.ShareLinkService
import com.hriyaan.photostorage.thumbnail.ThumbnailCacheFactory
import com.hriyaan.photostorage.worker.IndexSyncScheduler
import com.hriyaan.photostorage.worker.LocalDeleteScheduler
import com.hriyaan.photostorage.worker.SoftDeleteCleanupScheduler

class PhotoBackupApp : Application() {

    lateinit var prefsStore: PrefsStore
        private set

    lateinit var metadataDatabase: MetadataDatabase
        private set

    lateinit var indexShardManager: IndexShardManager
        private set

    lateinit var s3Uploader: S3Uploader
        private set

    lateinit var galleryRepository: GalleryRepository
        private set

    lateinit var deletionEngine: DeletionEngine
        private set

    lateinit var thumbnailCacheFactory: ThumbnailCacheFactory
        private set

    lateinit var indexRecoveryService: IndexRecoveryService
        private set

    lateinit var shareLinkDao: ShareLinkDao
        private set

    lateinit var shareLinkService: ShareLinkService
        private set

    lateinit var shareGalleryService: ShareGalleryService
        private set

    override fun onCreate() {
        super.onCreate()

        FirebaseApp.initializeApp(this)
        FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(true)

        prefsStore = PrefsStore(this)
        metadataDatabase = MetadataDatabase(this)
        indexShardManager = IndexShardManager(this, prefsStore, metadataDatabase)
        UploadNotificationManager(this).ensureChannels()

        galleryRepository = GalleryRepository(this, indexShardManager, prefsStore)
        indexShardManager.setInvalidationListener {
            galleryRepository.invalidate()
        }

        initializeCloudServices()

        IndexSyncScheduler.schedule(this)
        SoftDeleteCleanupScheduler.schedule(this)
        LocalDeleteScheduler.schedule(this)
    }

    fun initializeCloudServices() {
        val creds = prefsStore.getCredentials() ?: return
        if (::s3Uploader.isInitialized) return

        val client = S3ClientFactory.create(creds, S3Config.forBucket(creds.bucketName))
        s3Uploader = S3Uploader(client, creds.bucketName)
        deletionEngine = DeletionEngine(
            this, indexShardManager, s3Uploader, galleryRepository,
            MediaStoreDeleteLauncher { false }
        )
        thumbnailCacheFactory = ThumbnailCacheFactory(
            context = this,
            s3Uploader = s3Uploader,
            prefsStore = prefsStore,
            egressRecorder = { bytes ->
                prefsStore.setEgressBytesMonth(prefsStore.getEgressBytesMonth() + bytes)
            }
        )
        indexRecoveryService = IndexRecoveryService(
            this, s3Uploader, indexShardManager, prefsStore
        )
        shareLinkDao = metadataDatabase.shareLinkDao
        shareLinkService = ShareLinkService(this, s3Uploader, shareLinkDao, indexShardManager)
        shareGalleryService = ShareGalleryService(
            this,
            s3Uploader,
            metadataDatabase.shareGalleryDao,
            indexShardManager,
            ShareGalleryHtmlGenerator(this)
        )
    }
}
