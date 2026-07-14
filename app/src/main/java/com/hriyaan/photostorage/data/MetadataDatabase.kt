package com.hriyaan.photostorage.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.hriyaan.photostorage.cache.CloudAssetCacheDao

class MetadataDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {

    val deletedPhotoDao: DeletedPhotoDao by lazy { DeletedPhotoDaoImpl(this) }
    val shareLinkDao: ShareLinkDao by lazy { ShareLinkDao(this) }
    val shareGalleryDao: ShareGalleryDao by lazy { ShareGalleryDao(this) }
    val cloudAssetCacheDao: CloudAssetCacheDao by lazy { CloudAssetCacheDao(this) }

    override fun onCreate(db: SQLiteDatabase) {
        createDeletedPhotosTable(db)
        createShareLinksTable(db)
        createShareGalleriesTable(db)
        createCloudAssetCacheTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS ${UploadDatabase.TABLE_DELETED_PHOTOS}")
        db.execSQL("DROP TABLE IF EXISTS ${UploadDatabase.TABLE_SHARE_LINKS}")
        db.execSQL("DROP TABLE IF EXISTS ${UploadDatabase.TABLE_SHARE_GALLERIES}")
        db.execSQL("DROP TABLE IF EXISTS ${UploadDatabase.TABLE_CLOUD_ASSET_CACHE}")
        onCreate(db)
    }

    private fun createDeletedPhotosTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${UploadDatabase.TABLE_DELETED_PHOTOS} (
                ${UploadDatabase.COL_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${UploadDatabase.COL_FILENAME} TEXT NOT NULL,
                ${UploadDatabase.COL_SIZE} INTEGER NOT NULL,
                ${UploadDatabase.COL_DATE_TAKEN} INTEGER NOT NULL,
                ${UploadDatabase.COL_MEDIA_TYPE} TEXT NOT NULL,
                ${UploadDatabase.COL_BUCKET_ID} TEXT,
                ${UploadDatabase.COL_DELETED_AT} INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_deleted_photos_filename ON ${UploadDatabase.TABLE_DELETED_PHOTOS}(${UploadDatabase.COL_FILENAME})")
        db.execSQL("CREATE INDEX idx_deleted_photos_deleted_at ON ${UploadDatabase.TABLE_DELETED_PHOTOS}(${UploadDatabase.COL_DELETED_AT})")
    }

    private fun createShareLinksTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${UploadDatabase.TABLE_SHARE_LINKS} (
                ${UploadDatabase.COL_SHARE_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${UploadDatabase.COL_SHARE_UPLOAD_ID} INTEGER NOT NULL,
                ${UploadDatabase.COL_SHARE_PHOTO_B2_PATH} TEXT NOT NULL,
                ${UploadDatabase.COL_SHARE_URL} TEXT NOT NULL,
                ${UploadDatabase.COL_SHARE_CREATED_AT} INTEGER NOT NULL,
                ${UploadDatabase.COL_SHARE_EXPIRES_AT} INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_share_links_expires_at ON ${UploadDatabase.TABLE_SHARE_LINKS}(${UploadDatabase.COL_SHARE_EXPIRES_AT})")
        db.execSQL("CREATE INDEX idx_share_links_upload_id ON ${UploadDatabase.TABLE_SHARE_LINKS}(${UploadDatabase.COL_SHARE_UPLOAD_ID})")
    }

    private fun createShareGalleriesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${UploadDatabase.TABLE_SHARE_GALLERIES} (
                ${UploadDatabase.COL_SHARE_GALLERY_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${UploadDatabase.COL_SHARE_GALLERY_HTML_B2_PATH} TEXT NOT NULL,
                ${UploadDatabase.COL_SHARE_GALLERY_URL} TEXT NOT NULL,
                ${UploadDatabase.COL_SHARE_GALLERY_ITEM_COUNT} INTEGER NOT NULL,
                ${UploadDatabase.COL_SHARE_GALLERY_CREATED_AT} INTEGER NOT NULL,
                ${UploadDatabase.COL_SHARE_GALLERY_EXPIRES_AT} INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_share_galleries_expires_at ON ${UploadDatabase.TABLE_SHARE_GALLERIES}(${UploadDatabase.COL_SHARE_GALLERY_EXPIRES_AT})")
    }

    private fun createCloudAssetCacheTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${UploadDatabase.TABLE_CLOUD_ASSET_CACHE} (
                ${UploadDatabase.COL_CACHE_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${UploadDatabase.COL_CACHE_S3_KEY} TEXT NOT NULL UNIQUE,
                ${UploadDatabase.COL_CACHE_ASSET_TYPE} TEXT NOT NULL,
                ${UploadDatabase.COL_CACHE_LOCAL_PATH} TEXT NOT NULL,
                ${UploadDatabase.COL_CACHE_SIZE_BYTES} INTEGER NOT NULL,
                ${UploadDatabase.COL_CACHE_CREATED_AT} INTEGER NOT NULL,
                ${UploadDatabase.COL_CACHE_LAST_ACCESSED_AT} INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_cloud_asset_cache_s3_key ON ${UploadDatabase.TABLE_CLOUD_ASSET_CACHE}(${UploadDatabase.COL_CACHE_S3_KEY})")
        db.execSQL("CREATE INDEX idx_cloud_asset_cache_created_at ON ${UploadDatabase.TABLE_CLOUD_ASSET_CACHE}(${UploadDatabase.COL_CACHE_CREATED_AT})")
        db.execSQL("CREATE INDEX idx_cloud_asset_cache_last_accessed_at ON ${UploadDatabase.TABLE_CLOUD_ASSET_CACHE}(${UploadDatabase.COL_CACHE_LAST_ACCESSED_AT})")
    }

    companion object {
        const val DB_NAME = "metadata.sqlite"
        const val DB_VERSION = 1
    }
}
