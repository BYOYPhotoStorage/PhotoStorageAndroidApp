# Upload Architecture

End-to-end upload flow from photo discovery to cloud storage.

## Discovery Paths

There are three paths that discover new media and enqueue uploads:

### 1. Real-time via Foreground Service
**File:** `service/UploadForegroundService.kt:60-139`

- `ContentObserver` registered on `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` (and Video if enabled)
- 3-second debounce via `Handler.postDelayed()` (`DEBOUNCE_MS = 3000L`)
- On change: calls `handleMediaChange()` which scans MediaStore since `lastScanTimestamp`
- Filters by `first_backup_since` time bound and selected bucket IDs
- Dedup check, then inserts `UploadRecord` with `pending` status

### 2. Nightly Scan via WorkManager
**File:** `worker/NightlyScanWorker.kt:23-99`

- Periodic work scheduled at 02:00 local time
- Full MediaStore scan with `since` from input data or `lastScanTimestamp`
- Same dedup and enqueue logic as foreground service
- Triggers `UploadWorker.processQueue()` immediately if items enqueued

### 3. Manual Upload via Gallery Selection
**File:** `ui/GalleryActivity.kt:466-532`

- User selects LocalOnly items in gallery, taps Upload
- Bypasses time bounds and folder filters (user intent overrides scope)
- Inserts new records or resets failed/permanently_failed to pending
- Calls `UploadForegroundService.processQueueNow()` to trigger immediate processing

### 4. Initial Backfill (First Launch)
**File:** `worker/InitialBackfillWorker.kt:22-65`

- Triggered from `FirstBackupActivity` after user selects scope
- Scans all photos/videos since chosen timestamp
- Simpler logic: no dedup (assumes empty DB), direct enqueue

## Deduplication

**File:** `dedup/DuplicateDetector.kt:23-40`

Two-level check before enqueue:
1. **Fast path:** `uploadDao.findByFilenameAndSize(photo.filename, photo.size)` — if found and `dateTaken` matches, it's a duplicate
2. **Hash path:** Compute streaming SHA-256 (8KB buffer), check `uploadDao.findBySha256(hash)`

If either finds a match, the item is skipped.

## Queue Processing

**File:** `worker/UploadWorker.kt:42-133`

The upload queue consists of:
- `pending` items (never attempted)
- `failed` items that are retryable (`retryCount < 5`, `nextRetryAt <= now`)

Processing steps:
1. **UploadModeGate decision** — may defer based on mode (immediate/scheduled/hybrid) and Wi-Fi setting
2. **Folder filter** — if buckets selected, only process matching items
3. **Sequential processing** — one item at a time to avoid memory pressure
4. **Status update** — `uploading` → success (`uploaded`) or `failed`/`permanently_failed`
5. **Notification** — progress, completion, or permanent failure

## Retry Logic

**File:** `worker/UploadWorker.kt:375-389`

- Exponential backoff: `2^retryCount` minutes (2, 4, 8, 16, 32 min)
- After 5 retries → `permanently_failed`
- Auth errors (`InvalidAccessKeyId`, `SignatureDoesNotMatch`, `AccessDenied`) → immediately `permanently_failed` with auth notification

## Photo Upload

**File:** `worker/UploadWorker.kt:142-208`

1. Open input stream from `contentResolver`
2. Read bytes into memory
3. Upload photo bytes to B2 (`image/jpeg`)
4. Generate WebP thumbnail (200x200 max)
5. Upload thumbnail to B2 (`image/webp`)
6. Update record with paths and `uploadedAt`

## Video Upload

**File:** `worker/UploadWorker.kt:210-303`

1. Determine if compression needed based on quality mode and duration threshold
2. If compressing: transcode via `Transcoder` (Media3 Transformer) to target resolution
3. Upload original or compressed file
4. Generate thumbnail from first video frame
5. Upload thumbnail
6. Update record with `compressed` flag

## B2 Key Structure

**File:** `b2/S3KeyBuilder.kt:8-31`

Keys are organized by date:
```
photos/2026/05/25/filename.jpg
thumbnails/2026/05/25/filename.webp
videos/2026/05/25/filename.mp4
videos/2026/05/25/filename.compressed.mp4
```

Date format: `yyyy/MM/dd` in UTC timezone.
