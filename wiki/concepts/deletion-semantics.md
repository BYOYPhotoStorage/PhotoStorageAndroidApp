# Deletion Semantics

Deletion behavior varies by gallery view mode. The `DeletionEngine` handles per-mode semantics.

**File:** `gallery/DeletionEngine.kt:29-245`

## Per-Mode Behavior

### Local View Delete

**File:** `gallery/DeletionEngine.kt:107-131`

| Item Type | Behavior |
|-----------|----------|
| `CloudOnly` | Refused — "Photo is not on this device" |
| `LocalOnly` | Delete from MediaStore. If queued: hard-delete queue record unless uploaded (then mark `localPresent = false`). |
| `Synced` | Delete from MediaStore, mark `localPresent = false` in DB. Cloud copy remains. |

### Cloud View Delete

**File:** `gallery/DeletionEngine.kt:134-153`

| Item Type | Behavior |
|-----------|----------|
| `LocalOnly` | Refused — "Photo is not in the cloud" |
| `CloudOnly` | Delete B2 objects (photo + thumbnail), soft-delete in DB (`cloud_deleted_at` set) |
| `Synced` | Same as CloudOnly — deletes cloud copy, local remains |

### Merged View Delete

**File:** `gallery/DeletionEngine.kt:155-204`

| Item Type | Behavior |
|-----------|----------|
| `LocalOnly` | Same as Local view |
| `CloudOnly` | Same as Cloud view |
| `Synced` | **Both** — delete from MediaStore AND delete B2 objects. If both succeed, hard-delete DB record. If partial success, soft-delete or adjust `localPresent`. |

## Batch Deletion

**File:** `gallery/DeletionEngine.kt:43-74`

1. Collect all local URIs that need MediaStore deletion
2. Launch single `MediaStore.createDeleteRequest()` for batch approval
3. Process each item with the batch approval result
4. Invalidate gallery repository after batch

## MediaStore Delete Flow

**File:** `ui/GalleryActivity.kt:74-88`

- Uses `ActivityResultContracts.StartIntentSenderForResult()`
- `MediaStore.createDeleteRequest(contentResolver, uris)` creates IntentSender
- User sees system dialog for approval
- Result received in `deleteRequestLauncher` callback
- `CompletableDeferred<Boolean>` bridges callback to coroutine

## Cloud Object Deletion

**File:** `gallery/DeletionEngine.kt:207-224`

- Deletes photo B2 path and thumbnail B2 path in parallel (`async` + `awaitAll`)
- Handles `NoSuchKey` / `NotFound` as success (idempotent)
- Any failure → `DeletionResult.Failed`

## Soft Delete Cleanup

Soft-deleted records (`status = cloud_deleted`, `cloud_deleted_at` set) are hard-deleted after 24 hours by `SoftDeleteCleanupWorker`.

**File:** `worker/SoftDeleteCleanupWorker.kt:16-26`

Scheduled daily at 1-hour initial delay.
