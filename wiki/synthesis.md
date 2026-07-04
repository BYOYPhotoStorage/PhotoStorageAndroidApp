# Synthesis — Cross-Cutting Patterns & Evolution

This page captures recurring patterns, design tensions, and how the codebase evolved across commits.

## Design Tensions

### Manual Upload vs. Scope Enforcement
The app has two upload paths: automatic (background) and manual (user-selected). These have different scope requirements:
- **Automatic** should respect `first_backup_since` time bounds and folder selection
- **Manual** should upload whatever the user selects, regardless of scope

This tension caused bugs (commit `23e7efb`, fix `38ba86b`). The resolution: automatic paths enforce scope, manual path bypasses it.

**Files:** `service/UploadForegroundService.kt:207-210`, `worker/NightlyScanWorker.kt:45-48`, `ui/GalleryActivity.kt:466-532`

### START_STICKY vs. Auto-Upload Toggle
The foreground service uses `START_STICKY`, which means Android restarts it after the process is killed. But if the user disabled auto-upload, this restart is unwanted. The fix guards `onCreate` with an early return when auto-upload is disabled.

**File:** `service/UploadForegroundService.kt:75-84`

### Cloud-Only Items in Share Links
Gallery items in Cloud view have IDs prefixed with `cloud:${record.id}`, but in Merged view the same records appear as Synced with `synced:${record.id}`. The `findItemById` lookup initially only searched MERGED mode, breaking share links from Cloud view.

**File:** `ui/ShareLinkDialog.kt:135-141` — fix searches all view modes.

## Recurring Patterns

### PrefsStore as Feature Toggle Registry
`PrefsStore` grew from 3 keys (credentials) to 30+ keys spanning all features. It uses `EncryptedSharedPreferences` for everything — credentials, feature flags, settings, thresholds, timestamps.

**Pattern:** Each feature adds getter/setter with validation and defaults in the companion object.

**File:** `data/PrefsStore.kt`

### FileLogger as Cross-Cutting Concern
Diagnostics logging was added retroactively (commit `17a41f3`) and then expanded across all layers (commit `23e7efb`). Every major component now calls `FileLogger.getInstance(context)` for debug/info/warn/error entries.

**Pattern:** `val logger = FileLogger.getInstance(context)` at method start, log at entry/exit and decision points.

**File:** `data/FileLogger.kt:10-69`

### GalleryRepository Invalidation
After any mutation (upload, delete, status change), components call `galleryRepository.invalidate()` which clears the per-mode cache and emits to the `MutableSharedFlow`, triggering UI refresh.

**Files:** `gallery/GalleryRepository.kt:42-45`, `worker/UploadWorker.kt:100`, `gallery/DeletionEngine.kt:39`

### WorkManager Scheduler Pattern
Every periodic worker has a companion Scheduler object:
- `NightlyScanScheduler` — 02:00 daily
- `IndexSyncScheduler` — 03:00 daily
- `LocalDeleteScheduler` — 19:00 daily
- `SoftDeleteCleanupScheduler` — daily with 1h initial delay

Each uses `enqueueUniquePeriodicWork` with `UPDATE` or `KEEP` policy, plus a `runNow()` one-shot variant.

## Schema Evolution Story

The database schema evolved rapidly across 6 versions, always dropping/recreating (acceptable since no production users):

| Version | Changes | Commit |
|---------|---------|--------|
| 1 | Initial: basic uploads table | Initial commit |
| 2 | +retry_count, next_retry_at, sha256, created_at | a1d590a |
| 3 | +local_present, cloud_deleted_at | 81be1f3 |
| 4 | +media_type, original_path_b2, pending_local_delete, compressed | ab48d1b |
| 5 | +share_galleries table | 1f31d1e |
| 6 | +bucket_id | 23e7efb |

**File:** `data/UploadDatabase.kt:91-96` — `onUpgrade` always drops and recreates.

## Kotlin Idioms Used

- `runCatching { }` for S3 operations with `.onSuccess`/`.onFailure` handling
- `suspendCancellableCoroutine` for Media3 Transformer callback-to-coroutine bridge
- `sealed class` for type-safe results: `DuplicateResult`, `GalleryItem`, `ThumbnailSource`, `DeletionResult`, `UploadModeGate.Decision`
- `by lazy` for heavy initialization (ImageLoader, DAOs)
- `use { }` for all Cursor and database resource management
- `takeIf { } ?: return` for early validation

## Security Considerations

1. **Credentials encrypted at rest** via `EncryptedSharedPreferences` (AES-256 GCM)
2. **Presigned URLs** for sharing instead of exposing credentials
3. **No cleartext traffic** (`android:usesCleartextTraffic="false"` in manifest)
4. **DELETE permission not requested** — uses `MediaStore.createDeleteRequest` with user approval

## Performance Patterns

1. **Thumbnail disk cache**: 200MB limit in app cache dir, SHA-256 keyed
2. **Memory cache**: 20% of available heap for Coil
3. **DB reads off main thread**: `Dispatchers.IO` for all database operations
4. **Sequential queue processing**: UploadWorker processes one item at a time to avoid memory pressure
5. **Streaming SHA-256**: 8KB buffer for dedup to avoid loading entire files into memory
