# Build Log

Chronological append-only record of commits and architectural decisions.

## [2026-05-10] Initial commit
- Project skeleton: Android app with Kotlin, Gradle Kotlin DSL
- Package: `com.hriyaan.photostorage`
- Basic MainActivity, PhotoBackupApp, GalleryActivity

## [2026-05-10] Rename app id to com.hriyaan.photostorage

## [2026-05-16] Phase 1: Foundation
- CI/CD wrapper workflow for automated issue-to-PR pipeline
- `.claude/CLAUDE.md` project context

## [2026-05-16] Upload schema v2 — queue and retry columns
**Decision:** Add `retry_count`, `next_retry_at`, `sha256`, `created_at` to uploads table.
**Files:** `data/UploadDatabase.kt`, `data/UploadDao.kt`
- Bumps DB_VERSION to 2
- Drop/recreate on upgrade (no production data yet)
- New DAO methods: `getPendingQueue`, `getFailedRetryable`, `updateRetry`, `findBySha256`
- `STATUS_PERMANENTLY_FAILED` for final failure state

## [2026-05-16] PrefsStore Phase 2 extensions
**Decision:** Store auto-upload preferences in existing EncryptedSharedPreferences.
**Files:** `data/PrefsStore.kt`
- Keys: `auto_upload_enabled`, `wifi_only_uploads`, `last_scan_timestamp`

## [2026-05-16] Notification channels and UploadNotificationManager
**Files:** `notification/NotificationChannels.kt`, `notification/UploadNotificationManager.kt`
- Two channels: `upload_service` (LOW, no badge), `upload_events` (DEFAULT)
- Notifications: foreground, progress, completion, failure, auth-failure
- PendingIntents to GalleryActivity and OnboardingActivity

## [2026-05-16] UploadForegroundService with ContentObserver
**Decision:** Use foreground service with 3-second debounce for real-time photo detection.
**Files:** `service/UploadForegroundService.kt`
- MediaStore ContentObserver on EXTERNAL_CONTENT_URI
- Queries new photos via DATE_ADDED
- CoroutineScope + Mutex for concurrent upload protection
- START_STICKY for service restart resilience

## [2026-05-16] UploadWorker with retry logic
**Decision:** Exponential backoff 2/4/8/16 min, permanently_failed after 5 retries. 403 auth failures mark permanent with notification.
**Files:** `worker/UploadWorker.kt`
- `processQueue`: Wi-Fi check, drains pending + retryable sequentially
- `processSingle`: uploads photo + thumbnail to B2
- Handles SecurityException on content resolver access

## [2026-05-16] Duplicate detection, nightly scan, boot receiver
**Files:** `dedup/DuplicateDetector.kt`, `worker/NightlyScanWorker.kt`, `worker/NightlyScanScheduler.kt`, `receiver/BootCompletedReceiver.kt`
- Two-level dedup: filename+size+dateTaken (fast), then SHA-256 (streaming 8KB buffer)
- NightlyScanWorker: scans all MediaStore, dedups, enqueues, triggers upload
- Scheduled at 02:00 local with battery + network constraints
- BootCompletedReceiver: restarts service and scheduler on reboot

## [2026-05-16] Phase 2 gallery UI controls
**Files:** `ui/GalleryActivity.kt`
- Status bar with pending/retrying/failed counts (5s refresh)
- Auto-upload and Wi-Fi-only switches wired to PrefsStore
- Long-press retry for permanently_failed items
- POST_NOTIFICATIONS permission request on Tiramisu+

## [2026-05-16] Phase 2 wire-up
**Files:** `PhotoBackupApp.kt`, `MainActivity.kt`
- Notification channels initialized in PhotoBackupApp.onCreate
- MainActivity routing rewritten with early return for no-credentials

## [2026-05-16] Merge PR #2: phase2-auto-upload

## [2026-05-16] Upload schema v3 — local_present and cloud_deleted_at
**Decision:** Add soft-delete support for cloud objects.
**Files:** `data/UploadDatabase.kt`, `data/UploadDao.kt`
- Bumps DB_VERSION to 3
- Two new columns + supporting indexes
- Cloud-view queries, soft/hard delete, `replaceAll` for recovery

## [2026-05-17] Phase 3: Gallery views, deletion, index sync, recovery
**Decision:** Three gallery views (Local/Cloud/Merged) with per-mode caching. Index backup nightly. Recovery flow for new devices.
**Files:** `gallery/GalleryRepository.kt`, `gallery/DeletionEngine.kt`, `gallery/GalleryItem.kt`, `worker/IndexSyncWorker.kt`, `recovery/IndexRecoveryActivity.kt`, `recovery/IndexRecoveryService.kt`, `thumbnail/B2ThumbnailFetcher.kt`, `thumbnail/ThumbnailCacheFactory.kt`
- GalleryRepository: per-mode cache with MutableSharedFlow invalidation
- DeletionEngine: per-view delete semantics (local/cloud/both)
- IndexSyncWorker: nightly backup to B2 with SHA-256 hash gating
- IndexRecoveryService: download, validate, restore SQLite DB from B2
- B2ThumbnailFetcher: Coil custom fetcher with on-disk cache and egress recording

## [2026-05-17] Merge PR #3: phase3

## [2026-05-17] CI: Firebase distribution
**Decision:** Auto-distribute on push to main with run_number as versionCode.
**Files:** `.github/workflows/firebase-distribution.yml`, `app/build.gradle.kts`
- VERSION_CODE/VERSION_NAME from env vars with fallback for local builds
- "About" menu showing version via PackageManager

## [2026-05-17] Phase 4: Settings, video, sharing, cost dashboard, first-backup
**Major feature addition.**
**Files:** ~15 new files across `ui/`, `worker/`, `share/`, `cost/`, `media/`, `data/`
- Database migration v3→v4: `media_type`, `original_path_b2`, `pending_local_delete`, `compressed`
- Video support: MediaStoreScanner, MediaType, MediaItem, Transcoder (Media3)
- Upload pipeline: UploadModeGate, video branch in UploadWorker
- Local deletion: LocalDeleteWorker, LocalDeleteScheduler, LocalDeleteReviewActivity
- Cost dashboard: B2Pricing, CostDashboardService, CostDashboardActivity
- Sharing: ShareLinkService, ShareLinkDialog, ActiveShareLinksActivity, ShareGalleryService
- First-backup flow: FirstBackupActivity, InitialBackfillWorker
- Settings screen consolidating all Phase 2-4 toggles

## [2026-05-17] Back button on Settings
**Files:** `ui/SettingsActivity.kt`
- MaterialToolbar with navigation click handler

## [2026-05-17] Fix index sync + diagnostics logging
**Decision:** Remove WAL checkpoint(TRUNCATE) causing SQLITE_BUSY. Add file-based logger.
**Files:** `worker/IndexSyncWorker.kt`, `data/FileLogger.kt`, `ui/SettingsActivity.kt`
- ByteStream.fromBytes for consistency with photo uploads
- FileLogger: start/stop control, 15-min auto-stop, single log file
- Diagnostics section in Settings: toggle, upload to B2, clear

## [2026-05-17] Fix FileLogger directory creation
**Files:** `data/FileLogger.kt`
- Create logs directory on init
- Write start entry immediately

## [2026-05-24] Fix video upload
**Files:** `media/MediaStoreScanner.kt`, `worker/InitialBackfillWorker.kt`, `worker/NightlyScanWorker.kt`, `ui/GalleryActivity.kt`
- Include videos in gallery, backfill, and manual upload paths

## [2026-05-24] Detail view with swipe navigation
**Files:** `ui/DetailActivity.kt`, `ui/DetailAdapter.kt`
- ViewPager2 for left/right browsing
- Coil ImageLoader for full images (local URIs + B2 paths)
- Tapping gallery item opens detail instead of upload

## [2026-05-24] Multi-file gallery sharing via HTML page
**Files:** `share/ShareGalleryService.kt`, `share/ShareGalleryHtmlGenerator.kt`, `data/ShareGalleryDao.kt`, `data/ShareGalleryRecord.kt`, `assets/share_gallery_template.html`
- Self-contained HTML gallery with presigned URLs
- Template injection with JSON data
- Database v5: adds `share_galleries` table

## [2026-05-24] Date-range selection in onboarding
**Decision:** Replace binary today/all with timestamp-based scope.
**Files:** `ui/FirstBackupActivity.kt`, `data/PrefsStore.kt`, `data/MediaStoreQuery.kt`
- Options: new photos, last 2 weeks, last 4 weeks, all history, custom date
- `first_backup_since` as Long timestamp
- Backward compatibility for old string-based scope

## [2026-05-24] Folder selection for backup scope
**Decision:** Users can choose which photo folders to back up.
**Files:** `ui/FirstBackupActivity.kt`, `data/PrefsStore.kt`, `data/MediaStoreQuery.kt`
- New FOLDERS step in first-backup flow
- Also configurable from Settings
- All folders selected by default for backward compatibility
- MediaStore queries filtered by bucket_id

## [2026-05-25] Inline video playback, manual upload, initial scan
**Files:** `ui/DetailAdapter.kt`, `ui/GalleryActivity.kt`, `service/UploadForegroundService.kt`
- VideoView with MediaController in detail view
- Manual upload action in gallery selection mode
- Initial media scan on first service start (lastScan == 0)

## [2026-05-25] Firebase Crashlytics + default login helper + scanner NPE fix
**Files:** `PhotoBackupApp.kt`, `ui/OnboardingActivity.kt`, `media/MediaStoreScanner.kt`
- FirebaseApp.initializeApp + Crashlytics collection enabled
- Default credentials button for quick testing
- Null-safe cursor column access

## [2026-05-25] Fix video thumbnails and playback
**Files:** `thumbnail/VideoFrameFetcher.kt`, `ui/DetailAdapter.kt`
- VideoFrameFetcher Coil component via MediaMetadataRetriever
- Wait for VideoView onPrepared before calling start()

## [2026-05-25] Upload architecture analysis doc
**Files:** `docs/upload-architecture.md`
- Mermaid diagrams of upload flow
- Analysis of discovery, queue, and upload paths

## [2026-05-25] Upload flow diagnostics + scope enforcement fixes
**Major bugfix commit.**
**Files:** Multiple across all layers
- FileLogger calls added across all upload architecture
- Time bounds enforced in manual, service, and nightly discovery
- Folder filter enforced in manual upload and pending queue
- Auto-sync OFF clears pending queue and stops service enqueueing
- UploadForegroundService.onCreate guards against START_STICKY restart when disabled
- Merged view uses `first_backup_since` instead of `latestUploadedAt`
- Database v6: adds `bucket_id` column to uploads

## [2026-05-25] Fix manual upload filters and first_backup_since default
**Decision:** Manual upload should not be bound by time/folder scope.
**Files:** `ui/GalleryActivity.kt`, `data/PrefsStore.kt`
- Remove time bound and folder filters from manual upload
- Default `getFirstBackupSince()` returns 0L (all photos) instead of current time

## [2026-05-25] Fix crash in UploadForegroundService.onDestroy
**Files:** `service/UploadForegroundService.kt`
- Guard with `::prefsStore.isInitialized` for early-return case

## [2026-05-25] Fix share link from Cloud view
**Files:** `ui/ShareLinkDialog.kt` (GalleryRepository.findItemById)
- Search all view modes instead of only MERGED
- Cloud view IDs prefixed with `cloud:` don't match `synced:` prefix in merged view
