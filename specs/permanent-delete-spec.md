# Spec: Permanently delete B2 objects (no delete markers)

## Problem

Backblaze B2 buckets are versioned by default. When the app or e2e cleanup calls `deleteObject(key)` through the S3-compatible API, B2 does **not** remove the file; it inserts a **delete marker** as the latest version. An unversioned `GetObject(key)` then returns `NoSuchKey`, even though older versions are still visible in the Backblaze web UI.

This is the root cause of the missing-thumbnail bug reported on 2026-07-05: the gallery requests `thumbnails/2026/07/05/...`, the latest version is a delete marker, and the download fails with `NoSuchKey()`.

## Goal

Whenever the code intentionally deletes a cloud object, it must remove **all versions** of that object so that no delete marker remains and subsequent `GetObject` requests genuinely fail (i.e. the object no longer exists).

## Files that delete cloud objects

### Android app

| File | Function | What it deletes | Notes |
|------|----------|-----------------|-------|
| `app/src/main/java/com/hriyaan/photostorage/b2/S3Uploader.kt` | `deleteObject(path)` | Generic S3 object | The primitive everyone else uses. Must become version-aware or be replaced by a permanent-delete primitive. |
| `app/src/main/java/com/hriyaan/photostorage/gallery/DeletionEngine.kt` | `deleteCloudObjects(record)` | `photoB2Path` and `thumbnailB2Path` | Called from `deleteCloudMode` and `deleteMergedMode`. For compressed videos only the compressed key is tracked; `originalPathB2` is currently always `null`. |
| `app/src/main/java/com/hriyaan/photostorage/share/ShareGalleryService.kt` | `deleteExpiredGalleries(...)` | `htmlB2Path` | No production caller was found, but it should still use the permanent-delete primitive. |
| `app/src/main/java/com/hriyaan/photostorage/ui/SettingsActivity.kt` | `clearLogs()` | `logs/app.log` | Diagnostic log file; should also be permanently deleted. |

### e2e runner

| File | Function / helper | What it deletes | Notes |
|------|-------------------|-----------------|-------|
| `e2e-runner/cleanup_bucket.py` | `S3BucketClient.delete_key(key)` | Single S3 object | Uses `delete_object(Bucket=..., Key=...)` → creates delete marker. |
| `e2e-runner/cleanup_bucket.py` | `S3BucketClient.delete_keys(keys)` | Batch of S3 objects | Uses `delete_objects(...)` → creates delete markers. |
| `e2e-runner/lib/common.sh` | `cleanup_bucket`, `empty_upload_bucket`, `delete_remote_index` | Orchestrate `cleanup_bucket.py` | Pass `--tag`, `--all-test-media`, `--empty-bucket`, `--delete-key`. |
| `e2e-runner/run-scenario.sh` | `cleanup()` trap | Calls `cleanup_bucket` / `delete_media_by_tag` | Runs at scenario exit. |
| `e2e-runner/scenarios/idempotent-lifecycle.sh` | `scenario_cleanup()` and Step 1 | `--all-test-media` + `--empty-bucket` + remote index | The scenario that produced the observed delete markers. |
| `maestroTests/idempotent-lifecycle-delete-cloud.yaml` | UI flow | Drives the **app** to delete cloud objects | The app’s `DeletionEngine` is the actual deleter; fixing the app fixes this path. |
| `maestroTests/idempotent-lifecycle-delete-local.yaml` | UI flow | Drives the **app** to delete local-only objects | No cloud deletion. |

## Proposed solution

### App changes

1. **Add a permanent-delete primitive to `S3Uploader`**
   - Introduce `suspend fun deleteObjectPermanently(path: String): Result<Unit>`.
   - Implementation:
     - Call `ListObjectVersions` for the key.
     - Collect every version (including delete markers) and their `versionId`s.
     - Delete every version with `DeleteObjectRequest { key = path; versionId = versionId }`.
     - If the bucket is not versioned or the key has no versions, fall back to a single unversioned delete.
     - Treat `NoSuchKey` / `NotFound` as success.
   - Keep `deleteObject(path)` for backward compatibility, but migrate all internal callers to `deleteObjectPermanently`.

2. **Migrate callers**
   - `DeletionEngine.deleteCloudObjects(record)` → use `deleteObjectPermanently` for `photoB2Path` and `thumbnailB2Path`.
   - `ShareGalleryService.deleteExpiredGalleries(...)` → use `deleteObjectPermanently` for `htmlB2Path`.
   - `SettingsActivity.clearLogs()` → use `deleteObjectPermanently` for `LOGS_B2_PATH`.

3. **Track the original video key for deletion**
   - `UploadRecord.originalPathB2` is currently always `null` for compressed videos. When the app starts storing it, `DeletionEngine.deleteCloudObjects` should also delete it.

### e2e runner changes

1. **Update `cleanup_bucket.py`**
   - Add `delete_key_permanently(key)`:
     - Use `list_object_versions(Bucket=..., Prefix=key)` (or `Versions` + `DeleteMarkers`).
     - Delete every `VersionId` found for that key.
     - Ignore 404s.
   - Update `delete_keys(keys)` to call `delete_key_permanently` for each key.
   - Keep batching where possible, but because `delete_objects` without `VersionId` still creates delete markers, the batch must include explicit `VersionId`s.

2. **No shell-script changes required**
   - `common.sh`, `run-scenario.sh`, and the scenario scripts only orchestrate `cleanup_bucket.py`; fixing the Python script fixes all of them.

### Safety / edge cases

- **Unversioned buckets**: `ListObjectVersions` returns empty; fall back to unversioned delete.
- **Already deleted / 404**: Treat as success.
- **No permissions for `ListObjectVersions`**: Log clearly and surface an error rather than silently creating delete markers.
- **Large version counts**: Cap batch size at 1000 for `DeleteObjects` calls.
- **Index file**: `IndexSyncWorker` overwrites `index/photo-storage-index.sqlite`; no explicit delete is currently needed. If a delete is added later, it must use the permanent-delete primitive.

## Verification

1. **Unit tests**
   - Add tests for `S3Uploader.deleteObjectPermanently` that verify it calls `ListObjectVersions` and then deletes each returned `versionId`.

2. **Manual test**
   - Upload a photo through the app.
   - Confirm `photoB2Path` and `thumbnailB2Path` exist in B2.
   - Delete the photo from the cloud in the app.
   - Verify via the B2 web UI that **no versions** (including delete markers) remain for either key.
   - Verify the app no longer shows the item in the cloud gallery.

3. **e2e test**
   - Run `idempotent-lifecycle`.
   - After the cloud-delete step, assert that `ListObjectVersions` returns nothing for the deleted keys.
   - Assert the app’s gallery does not show error thumbnails for the deleted items.

## Open questions

- Should we also add a B2 lifecycle rule to the bucket that automatically purges noncurrent versions after N days as a backstop? This would hide the bug but not fix the underlying behavior.
- Should `deleteObjectPermanently` delete **only** the object, or also abort any in-progress multipart uploads for that key? (Out of scope unless multipart uploads are introduced later.)

## Related files to modify

- `app/src/main/java/com/hriyaan/photostorage/b2/S3Uploader.kt`
- `app/src/main/java/com/hriyaan/photostorage/gallery/DeletionEngine.kt`
- `app/src/main/java/com/hriyaan/photostorage/share/ShareGalleryService.kt`
- `app/src/main/java/com/hriyaan/photostorage/ui/SettingsActivity.kt`
- `e2e-runner/cleanup_bucket.py`
- `app/src/test/java/com/hriyaan/photostorage/b2/S3UploaderTest.kt` (new)
