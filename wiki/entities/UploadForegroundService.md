# UploadForegroundService

Foreground service that monitors MediaStore for new photos/videos and triggers uploads.

**File:** `service/UploadForegroundService.kt:39-311`

## Lifecycle

### onCreate()

**File:** `service/UploadForegroundService.kt:75-139`

1. Check auto-upload enabled (early return + stopSelf if disabled)
2. Initialize DAO, prefs, notification manager, duplicate detector
3. Create S3 client and UploadWorker
4. Start foreground with notification
5. Register ContentObservers (images + optional video)
6. Register prefs listener for video toggle changes
7. If `lastScan == 0`, trigger full scan immediately

### onStartCommand()

**File:** `service/UploadForegroundService.kt:141-149`

- Returns `START_STICKY` (Android restarts service if killed)
- Handles `ACTION_PROCESS_QUEUE` intent action

### onDestroy()

**File:** `service/UploadForegroundService.kt:151-161`

- Unregisters ContentObservers
- Unregisters prefs listener
- Cancels handler callbacks
- Cancels coroutine scope
- Guarded by `::prefsStore.isInitialized` (fix for early-return case)

## ContentObserver

**File:** `service/UploadForegroundService.kt:60-73`

- Image observer: always registered on `MediaStore.Images.Media.EXTERNAL_CONTENT_URI`
- Video observer: registered dynamically when `videosEnabled = true`
- Both trigger `scheduleDebouncedScan()` with 3-second debounce

## handleMediaChange()

**File:** `service/UploadForegroundService.kt:191-251`

1. Get `lastScanTimestamp` and `firstBackupSince`
2. Scan MediaStore images and videos since last scan
3. Filter by `first_backup_since` time bound
4. Filter by selected buckets
5. Deduplicate each item
6. Insert `UploadRecord` with `pending` status
7. Update `lastScanTimestamp`
8. Invalidate gallery repository
9. Trigger upload worker

## Companion Object Methods

**File:** `service/UploadForegroundService.kt:283-309`

```kotlin
fun start(context: Context)      // Start foreground service
fun processQueueNow(context: Context)  // Start with PROCESS_QUEUE action
fun stop(context: Context)       // Stop service
```

## Key Constants

```kotlin
private const val DEBOUNCE_MS = 3000L
private const val KEY_VIDEOS_ENABLED = "videos_enabled"
private const val ACTION_PROCESS_QUEUE = "com.hriyaan.photostorage.action.PROCESS_QUEUE"
```
