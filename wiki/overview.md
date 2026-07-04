# PhotoStorage — High-Level Overview

PhotoStorage is an Android app that automatically backs up photos and videos to Backblaze B2 (S3-compatible) cloud storage. It features a local gallery with three view modes, automatic upload with deduplication, video transcoding, shareable links, cost tracking, and local storage management.

## Technology Stack

| Layer | Technology | Version |
|-------|-----------|---------|
| Language | Kotlin | 2.2.10 |
| Build | Gradle (Kotlin DSL) | AGP 9.1.1 |
| Min SDK | Android | 33 |
| Target/Compile SDK | Android | 34 |
| Java | | 17 |
| UI | XML + ViewBinding | (NOT Compose) |
| Async | Kotlin Coroutines | 1.8.1 |
| Image Loading | Coil + Glide | Coil 2.7.0, Glide 4.16.0 |
| Cloud Storage | AWS S3 SDK (Kotlin) | 1.6.46 |
| HTTP Engine | Smithy OkHttp | 1.0.0 |
| Security | EncryptedSharedPreferences | 1.1.0-alpha06 |
| Background Work | WorkManager | 2.9.0 |
| Video | Media3 Transformer | 1.4.1 |
| Crash Reporting | Firebase Crashlytics | BOM 33.13.0 |

## App Architecture

### Traditional Activities (NOT single-Activity)

The app uses a traditional multi-Activity architecture with explicit navigation:

```
MainActivity (router) → OnboardingActivity → FirstBackupActivity → GalleryActivity
                                    ↓
                           IndexRecoveryActivity (if needed)
```

**File:** `MainActivity.kt:18-33` — routing logic based on credential/recovery/first-backup state.

### Package Organization

```
com.hriyaan.photostorage/
  data/          — Data models, database, preferences
  b2/            — S3/B2 cloud storage integration
  ui/            — Activities, Adapters, Dialogs
  gallery/       — Gallery domain: items, repository, deletion
  media/         — MediaStore scanning, video transcoding
  worker/        — WorkManager background workers + schedulers
  service/       — Foreground service for real-time upload
  thumbnail/     — Thumbnail generation and Coil fetchers
  share/         — Share link and gallery HTML generation
  cost/          — B2 cost calculation and dashboard
  notification/  — Notification channels and manager
  receiver/      — Boot receiver, delete intent receiver
  recovery/      — Index recovery activity and service
  dedup/         — Duplicate detection
```

## Core Data Flow

### Upload Pipeline

1. **Discovery**: MediaStore ContentObserver (real-time) or NightlyScanWorker (periodic)
2. **Deduplication**: Two-level check — filename+size+date, then SHA-256 hash
3. **Queue**: SQLite inserts with `pending` status
4. **Upload**: UploadWorker processes queue sequentially — photo + thumbnail to B2
5. **Retry**: Exponential backoff (2/4/8/16 min), max 5 retries → `permanently_failed`

**Key files:**
- Discovery: `service/UploadForegroundService.kt:191-251`, `worker/NightlyScanWorker.kt:23-99`
- Deduplication: `dedup/DuplicateDetector.kt:23-40`
- Queue: `data/UploadDao.kt:44-67`
- Upload: `worker/UploadWorker.kt:42-133`
- Retry: `worker/UploadWorker.kt:375-389`

### Gallery Views

Three view modes with distinct data sources:

| View | Data Source | Description |
|------|------------|-------------|
| Local | MediaStore only | Device photos with optional queue status |
| Cloud | SQLite (uploaded) | Cloud-backed photos, may or may not be local |
| Merged | MediaStore + SQLite | Union with sync status: LocalOnly, CloudOnly, Synced |

**File:** `gallery/GalleryRepository.kt:47-193` — `loadLocal()`, `loadCloud()`, `loadMerged()`

### Database Schema (v6)

**Table: `uploads`**
```sql
id INTEGER PRIMARY KEY AUTOINCREMENT
local_uri TEXT NOT NULL
filename TEXT NOT NULL
size INTEGER NOT NULL
date_taken INTEGER NOT NULL
photo_b2_path TEXT
thumbnail_b2_path TEXT
status TEXT NOT NULL DEFAULT 'pending'
uploaded_at INTEGER
retry_count INTEGER NOT NULL DEFAULT 0
next_retry_at INTEGER
sha256 TEXT
created_at INTEGER NOT NULL DEFAULT 0
local_present INTEGER NOT NULL DEFAULT 1
cloud_deleted_at INTEGER
media_type TEXT NOT NULL DEFAULT 'photo'
original_path_b2 TEXT
pending_local_delete INTEGER NOT NULL DEFAULT 0
compressed INTEGER NOT NULL DEFAULT 0
bucket_id TEXT
```

**Tables: `share_links`, `share_galleries`**

**File:** `data/UploadDatabase.kt:24-89`

## Key Architectural Decisions

1. **SQLite over Room**: Direct SQLiteOpenHelper for simplicity, explicit schema control, and easy onUpgrade (drop/recreate during early development).

2. **B2 over AWS S3**: Backblaze B2 chosen for cost ($0.006/GB/month). Uses AWS S3-compatible API via `aws.sdk.kotlin:s3`.

3. **No DI framework**: Manual dependency wiring in `PhotoBackupApp.kt:57-108`. No Hilt/Dagger to keep build simple.

4. **Foreground Service + WorkManager hybrid**: Foreground service for real-time detection with ContentObserver; WorkManager for periodic scans, index sync, and cleanup.

5. **Coil for thumbnails, VideoView for playback**: Coil with custom Fetchers for B2 thumbnails and video frames. VideoView (not ExoPlayer) for inline playback simplicity.

6. **Presigned URLs for sharing**: B2 presigned GET URLs with configurable TTL (1h/24h/7d) for single items and HTML galleries.

7. **EncryptedSharedPreferences for credentials**: AES-256 GCM encryption for B2 credentials at rest.
