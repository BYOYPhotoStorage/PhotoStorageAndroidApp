# PhotoBackupApp

Application singleton. Central dependency wiring and initialization.

**File:** `PhotoBackupApp.kt:25-109`

## Properties

All lateinit, private set:

| Property | Type | Initialized |
|----------|------|-------------|
| `prefsStore` | `PrefsStore` | onCreate |
| `uploadDatabase` | `UploadDatabase` | onCreate |
| `s3Uploader` | `S3Uploader` | onCreate (if credentials) |
| `galleryRepository` | `GalleryRepository` | onCreate |
| `deletionEngine` | `DeletionEngine` | onCreate (if credentials) |
| `thumbnailCacheFactory` | `ThumbnailCacheFactory` | onCreate (if credentials) |
| `indexRecoveryService` | `IndexRecoveryService` | onCreate (if credentials) |
| `shareLinkDao` | `ShareLinkDao` | onCreate (if credentials) |
| `shareLinkService` | `ShareLinkService` | onCreate (if credentials) |
| `shareGalleryService` | `ShareGalleryService` | onCreate (if credentials) |

## onCreate()

**File:** `PhotoBackupApp.kt:57-108`

### Always initialized:
1. `FirebaseApp.initializeApp(this)`
2. `FirebaseCrashlytics` collection enabled
3. `PrefsStore`
4. `UploadDatabase`
5. Notification channels
6. `GalleryRepository`

### Conditional (if credentials exist):
7. `S3Client` + `S3Uploader`
8. `DeletionEngine`
9. `ThumbnailCacheFactory` (with egress recorder)
10. `IndexRecoveryService`
11. `ShareLinkDao`, `ShareLinkService`, `ShareGalleryService`

### Schedulers (always):
12. `IndexSyncScheduler.schedule(this)`
13. `SoftDeleteCleanupScheduler.schedule(this)`
14. `LocalDeleteScheduler.schedule(this)`

### Legacy migration:
15. If credentials + auto-upload + first backup not completed: set `firstBackupSince=0`, `videosEnabled=false`, mark complete

## Design Decision: No DI Framework

Dependencies are manually wired in `onCreate()`. This is a deliberate choice to avoid Hilt/Dagger complexity. Trade-off: more boilerplate, but simpler build and easier to follow.
