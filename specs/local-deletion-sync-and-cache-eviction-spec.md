# Spec: Sync local deletions to cloud + manual free-up device storage

## Problem

Users often take a burst of photos, the app uploads all of them, then the user opens the system Photos app and deletes the bad shots. Today the cloud copies of those deleted local photos remain forever, because the app only detects the local absence and reclassifies the item as `CloudOnly`. There is no automatic cleanup.

Separately, users want a safe way to free up device storage after photos have been uploaded. If they delete local photos manually through the Photos app while Feature A is enabled, those photos will also be deleted from the cloud. They need an app-controlled button that deletes **only the local copies** of already-uploaded photos while leaving the cloud copies untouched.

## Goals

1. **Sync local deletions to cloud (opt-in, off by default).**  
   When enabled, any local deletion of an uploaded photo is also propagated to the cloud: the cloud object, thumbnail, and local SQLite row are immediately and permanently deleted.

2. **Manual "free up device storage" (always available).**  
   A Settings button lets the user delete **only the local copies** of uploaded photos that are still on the device. The user can choose to include only photos taken more than Y days ago (to keep recent photos available for sorting/review). Cloud copies always persist.

- Feature B default age filter (`free_up_storage_age_days`): **30 days**.

## Current behavior

- `UploadForegroundService` registers `ContentObserver`s on `MediaStore.Images`/`Videos`, but `handleMediaChange()` only scans for **new** media to upload.
- `NightlyScanWorker` does the same incremental scan for uploads.
- When a local file disappears, `GalleryRepository` renders the item as `CloudOnly`; the S3 objects and DB record remain.
- `DeletionEngine.deleteCloudObjects()` already knows how to delete all S3 keys for a record (`photoB2Path`, `thumbnailB2Path`, `originalPathB2`).
- `LocalDeleteWorker` already marks uploaded records as `pendingLocalDelete` based on an auto-delete strategy and shows a notification that opens `LocalDeleteReviewActivity`.
- `LocalDeleteReviewActivity` deletes the selected local `Uri`s via `MediaStore.createDeleteRequest` and then sets `localPresent = false`.

## Proposed solution

### Settings

Add a new section in `SettingsActivity` under **Storage management**.

| Setting | Type | Default | PrefsStore key |
|---|---|---|---|
| Sync local deletions to cloud | Switch | Off | `sync_local_deletions_enabled` |
| Free up photos taken more than X days ago | EditText (int) | 30 | `free_up_storage_age_days` |
| Free up device storage now | Button | — | — |

Int values for Feature B coerced to `0..365`. `0` means "all uploaded photos".

### Feature A: Sync local deletions to cloud

Create `LocalDeletionSyncHelper` in `com.hriyaan.photostorage.worker`.

```kotlin
object LocalDeletionSyncHelper {
    suspend fun sync(
        context: Context,
        prefs: PrefsStore,
        dao: UploadDao,
        s3Uploader: S3Uploader
    ): SyncStats

    data class SyncStats(val checked: Int, val cloudDeleted: Int)
}
```

Behavior:
1. Return early if `sync_local_deletions_enabled` is false.
2. Throttle to at most once every 5 minutes (persist `last_local_deletion_sync_at`).
3. Query uploaded records with `localPresent = true`, `cloudDeletedAt IS NULL`, `uploadedAt IS NOT NULL`, and `pendingLocalDelete = false`.
4. For each record, check `ThumbnailSourceResolver.isLocalUriAvailable(context, Uri.parse(record.localUri))`.
5. If the local URI is gone:
   - Delete cloud objects with `s3Uploader.deleteObjectPermanently` for `photoB2Path`, `thumbnailB2Path`, `originalPathB2`.
   - On success, **hard-delete** the DB record immediately.
   - On failure, log and leave the record unchanged for retry.

There is no time window and no soft-delete. If the user restores the photo later from cloud via the existing restore flow, it will be treated as a new addition.

Call sites:
- `UploadForegroundService.handleMediaChange()` — after the new-media scan.
- `NightlyScanWorker.doWork()` — before returning success.

### Feature B: Manual free-up device storage

This reuses the existing `LocalDeleteReviewActivity` flow. No new worker or notification is needed.

Create `FreeUpStorageHelper` in `com.hriyaan.photostorage.worker` (or `gallery`):

```kotlin
object FreeUpStorageHelper {
    suspend fun launchReview(context: Context, prefs: PrefsStore, dao: UploadDao): Result<Int>
}
```

Settings button flow:
1. User taps **Free up device storage now**.
2. Query uploaded records where:
   - `status = 'uploaded'`
   - `cloudDeletedAt IS NULL`
   - `localPresent = true`
   - `pendingLocalDelete = false`
   - If `free_up_storage_age_days > 0`: `dateTaken <= now - days * 86_400_000L`
3. If none, show toast and finish.
4. Mark returned records as `pendingLocalDelete = true`.
5. Start `LocalDeleteReviewActivity` with `Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP`.
6. Existing `LocalDeleteReviewActivity`:
   - Loads `dao.getPendingLocalDelete()`.
   - Shows the count and total size of the listed records in the subhead (existing behavior).
   - User reviews, can uncheck items.
   - On confirm, deletes local `Uri`s via `MediaStore.createDeleteRequest`.
   - On approval, sets `localPresent = false` and clears `pendingLocalDelete`.
   - Cloud copies remain.

**Note:** the age filter uses `dateTaken` (when the photo was taken), not `uploadedAt`. This keeps deletion/free-up behavior consistent with the sharded index, which partitions records by `dateTaken`.

No DB schema change is needed for this feature because it reuses `pendingLocalDelete`.

## Data model changes

### `UploadRecord`

No changes needed. Both features operate on existing fields.

### `UploadDatabase`

No schema changes are required.

### `UploadDao`

New method for Feature A:
```kotlin
fun getLocalPresentUploaded(): List<UploadRecord>
```

New method for Feature B:
```kotlin
fun getUploadedLocalPresentBefore(dateTaken: Long): List<UploadRecord>
```

Both return uploaded rows (`status = 'uploaded'`, `cloudDeletedAt IS NULL`) with `localPresent = true` and `pendingLocalDelete = false`, ordered by `dateTaken ASC`.

**Note:** all age-based local-delete queries must use `dateTaken` instead of `uploadedAt`. This includes `getEligibleForLocalDelete`, `getOldestUploaded`, and `countUploadsSince` if it is used for the after-count strategy. The `date_taken` column already exists, is `NOT NULL`, and is indexed, so no schema migration is required.

Also update user-facing strings in `strings.xml` and `LocalDeleteReviewActivity` so labels and details refer to when the photo was **taken**, not when it was uploaded.

## Files to create

- `app/src/main/java/com/hriyaan/photostorage/worker/LocalDeletionSyncHelper.kt`
- `app/src/main/java/com/hriyaan/photostorage/worker/FreeUpStorageHelper.kt`
- `app/src/test/java/com/hriyaan/photostorage/worker/LocalDeletionSyncHelperTest.kt`
- `app/src/test/java/com/hriyaan/photostorage/worker/FreeUpStorageHelperTest.kt`

## Files to modify

- `app/src/main/java/com/hriyaan/photostorage/data/UploadDao.kt`
- `app/src/main/java/com/hriyaan/photostorage/data/PrefsStore.kt`
- `app/src/main/java/com/hriyaan/photostorage/service/UploadForegroundService.kt`
- `app/src/main/java/com/hriyaan/photostorage/worker/NightlyScanWorker.kt`
- `app/src/main/java/com/hriyaan/photostorage/ui/SettingsActivity.kt`
- `app/src/main/res/layout/activity_settings.xml`
- `app/src/main/res/values/strings.xml`

## Safety / edge cases

- **Opt-in by default for Feature A.** Feature A is off out of the box. Feature B is a manual action and is always available.
- **Feature A has no time limit.** Any local deletion of an uploaded photo triggers cloud deletion. Users who want to keep cloud backups must leave Feature A disabled.
- **Feature A is immediate and permanent.** It hard-deletes cloud objects and the DB record; there is no soft-delete state.
- **Feature A skips `pendingLocalDelete` records.** Feature B and the auto-delete worker mark records `pendingLocalDelete = true` before deleting local copies via `MediaStore.createDeleteRequest`. The `ContentObserver` will fire, but Feature A's query excludes `pendingLocalDelete = true`, so it will not accidentally delete the cloud copies of photos the user intentionally wanted to keep in the cloud.
- **Feature B never touches cloud.** It only marks local copies for deletion and uses the existing local-delete review flow.
- **Cloud delete failures do not lose the DB record.** If `deleteObjectPermanently` fails, the record is left as-is so the next scan can retry.
- **Upload-in-progress race.** The sync helper only looks at `STATUS_UPLOADED` records, so it will not interfere with active uploads.
- **Multi-device not in scope.** The decision is made per-device based on local state.
- **No schema migration.** Both features reuse existing columns.

## Verification

### Unit tests

- `LocalDeletionSyncHelperTest`:
  - When disabled, returns zeros and does nothing.
  - When local URI gone, deletes cloud objects and hard-deletes record.
  - When local URI still present, no state change.
  - Cloud delete failure leaves record unchanged.
  - Records with `uploadedAt = null` are skipped.
  - Records marked `pendingLocalDelete = true` are skipped (prevents Feature B deletions from triggering cloud deletes).

- `FreeUpStorageHelperTest`:
  - When no local-present uploaded records, returns failure/empty and does not launch review.
  - When age filter is 0, includes all local-present uploaded records.
  - When age filter is 30, includes only records with `dateTaken <= cutoff`.
  - Excludes records already marked `pendingLocalDelete` by the auto-delete worker.
  - Marks included records as `pendingLocalDelete`.
  - Computes and exposes the total size of the records that will be freed.

### Manual tests

1. **Feature A:**
   - Enable setting.
   - Take a photo, let it upload.
   - Delete the photo in the system Photos app.
   - Wait for the foreground service/MediaStore observer to fire (or trigger `NightlyScanScheduler.runNow`).
   - Verify the cloud object no longer exists in B2, the thumbnail is gone, and the item is gone from the app's cloud gallery.
   - Verify the SQLite row is hard-deleted.
   - Repeat with a photo taken 20 days ago and confirm it is also deleted from cloud.

2. **Feature B:**
   - Have 70 recent uploaded photos and 50 old uploaded photos on the device.
   - Set "Free up photos taken more than X days ago" to 30.
   - Tap **Free up device storage now**.
   - Verify the review screen shows only the 50 old photos.
   - Confirm.
   - Verify the 50 old photos are removed from device MediaStore but still appear in the app's cloud gallery.
   - Verify the 70 recent photos remain on the device.

3. **Feature A + Feature B interaction:**
   - Enable Feature A.
   - Have uploaded photos older than 30 days on the device.
   - Use Feature B to free up those photos.
   - Verify the cloud copies remain even though the local copies were deleted via `MediaStore.createDeleteRequest`.
   - Verify the `ContentObserver` did not trigger cloud deletion for those records.

### Build/lint
- `./gradlew test --console=plain --quiet`
- `./gradlew lint --console=plain --quiet`

## Open questions

None.
