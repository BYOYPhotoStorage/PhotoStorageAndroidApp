# Local deletion sync — restore re-upload design notes

## Context

This document captures the current implementation state for syncing local deletions to the cloud (Feature A) and the additional work needed so that photos restored from the system Trash are automatically re-uploaded.

The original spec is in [`local-deletion-sync-and-cache-eviction-spec.md`](./local-deletion-sync-and-cache-eviction-spec.md).

## What changed

### 1. Hard-delete on Feature A cloud deletion

The original implementation soft-deleted the `uploads` row (`status = cloud_deleted`, `localPresent = false`). That left a stale row that:

- made the duplicate detector skip the restored photo, and
- caused the cloud copy of a manually re-uploaded restored photo to be deleted again.

The sync helper now hard-deletes the `uploads` row immediately after the cloud objects are deleted successfully.

**Files:**
- `app/src/main/java/com/hriyaan/photostorage/worker/LocalDeletionSyncHelper.kt`
- `app/src/main/java/com/hriyaan/photostorage/worker/LocalDeletionContracts.kt`
- `app/src/test/java/com/hriyaan/photostorage/worker/LocalDeletionSyncHelperTest.kt`

### 2. Remove the old restore helper

`LocalDeletionRestoreHelper` was written to re-enqueue photos from `STATUS_CLOUD_DELETED` rows. It only worked when the restored photo kept the same URI, which Android usually does not. It is no longer needed with hard-delete and has been removed.

### 3. Track deleted photos so restores can be detected

On Samsung/Android 13 test devices, restoring a photo from Trash does **not** update `date_added` or `date_modified`. An incremental MediaStore scan by date therefore never sees the restored photo.

To handle this, a new `deleted_photos` table tracks photos that Feature A deleted:

| Column | Purpose |
|---|---|
| `filename` | Match against `MediaStore.DISPLAY_NAME` |
| `size` | Verify the restored file is the same photo |
| `date_taken` | Verify the restored file is the same photo |
| `media_type` | Use the correct image/video MediaStore URI |
| `bucket_id` | Preserved for future bucket filtering |
| `deleted_at` | 24-hour lookback window |

On every scan trigger, `RestoreDetectionHelper` looks for non-trashed MediaStore items matching recent `deleted_photos` entries. When found, it inserts a new `STATUS_PENDING` row and removes the tracking entry.

**Files:**
- `app/src/main/java/com/hriyaan/photostorage/data/DeletedPhotoRecord.kt`
- `app/src/main/java/com/hriyaan/photostorage/data/DeletedPhotoDao.kt`
- `app/src/main/java/com/hriyaan/photostorage/worker/RestoreDetectionHelper.kt`
- `app/src/main/java/com/hriyaan/photostorage/data/UploadDatabase.kt` (schema version bumped to 8)

### 4. Scanner hardening

`MediaStoreScanner` now excludes trashed items (`IS_TRASHED = 0 OR IS_TRASHED IS NULL`) from all scans. This prevents the app from accidentally trying to upload photos that are currently in Trash.

**File:**
- `app/src/main/java/com/hriyaan/photostorage/media/MediaStoreScanner.kt`

## Data flow

### Delete with Feature A enabled

1. User deletes a photo in the system Photos app.
2. MediaStore observer fires → `UploadForegroundService.handleMediaChange()`.
3. Incremental scan runs; the deleted photo is not returned because it is trashed.
4. `LocalDeletionSyncHelper` sees the uploaded row whose `localUri` is no longer available.
5. Cloud objects (`photoB2Path`, `thumbnailB2Path`, `originalPathB2`) are deleted.
6. On success, the `uploads` row is **hard-deleted**.
7. A row is inserted into `deleted_photos` with the photo’s metadata.

### Restore from Trash

1. User restores the photo.
2. MediaStore observer fires again.
3. Incremental scan still does not return the photo because `date_added`/`date_modified` were not updated.
4. `RestoreDetectionHelper` queries `deleted_photos` and MediaStore for a non-trashed match by filename/size/dateTaken.
5. A new `STATUS_PENDING` row is inserted with the restored URI.
6. `UploadWorker` uploads the photo as a new upload.

## Call sites

- `UploadForegroundService.handleMediaChange()` runs the incremental scan, then `LocalDeletionSyncHelper`, then `RestoreDetectionHelper`, then triggers the upload worker.
- `NightlyScanWorker.doWork()` does the same sequence.

## Safety / edge cases

- **Only Feature A deletions are tracked.** Photos deleted by Feature B (free-up storage) or manual local deletion in the gallery are not tracked, because the cloud copy is intentionally kept.
- **Tracking expires after 24 hours.** Old `deleted_photos` rows are cleaned up on every restore check.
- **Filename collisions are unlikely** because `size` and `dateTaken` are also verified.
- **Cloud delete failures do not track the photo.** If `deleteObjectPermanently` fails, the `uploads` row and cloud objects remain unchanged, and nothing is written to `deleted_photos`.

## Verification

Unit tests:
- `./gradlew test --console=plain --quiet`

Lint:
- `./gradlew lint --console=plain --quiet`

Manual test (the scenario that failed on device):
1. Enable Feature A.
2. Take a photo and let it upload.
3. Delete the photo in the system Photos app.
4. Wait for the foreground service to run `LocalDeletionSyncHelper`.
5. Restore the photo from Trash.
6. Wait for the next MediaStore observer trigger.
7. Verify the photo is re-uploaded and appears in the cloud gallery.

## Open considerations

- The 24-hour lookback window means restores after 24 hours will not be auto-detected. The user can still manually upload via the gallery.
- If a restored photo’s filename, size, or `dateTaken` changed during restore, it will not be matched. This is rare but possible with some gallery apps or cloud restore paths.
- The `deleted_photos` table is intentionally separate from `uploads` so that the duplicate detector and sync helper remain simple and the `uploads` table never holds stale rows.
