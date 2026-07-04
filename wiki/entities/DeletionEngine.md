# DeletionEngine

Handles per-mode deletion semantics across local MediaStore and B2 cloud storage.

**File:** `gallery/DeletionEngine.kt:29-245`

## Constructor

```kotlin
class DeletionEngine(
    private val context: Context,
    private val uploadDao: UploadDao,
    private val s3Uploader: S3Uploader,
    private val galleryRepository: GalleryRepository,
    private val mediaStoreDeleteLauncher: MediaStoreDeleteLauncher
)
```

## delete()

**File:** `gallery/DeletionEngine.kt:37-41`

Deletes a single item. Invalidates gallery cache if state changed.

## deleteBatch()

**File:** `gallery/DeletionEngine.kt:43-74`

1. Collect all local URIs needing MediaStore deletion
2. Launch single batch delete request
3. Process each item individually with batch approval result
4. Return `BatchDeletionResult` with succeeded/refused/failed counts

## deleteOne()

**File:** `gallery/DeletionEngine.kt:97-105`

Routes to mode-specific handler:
- `LOCAL` → `deleteLocalMode()`
- `CLOUD` → `deleteCloudMode()`
- `MERGED` → `deleteMergedMode()`

## deleteLocalMode()

**File:** `gallery/DeletionEngine.kt:107-131`

| Item Type | Action |
|-----------|--------|
| CloudOnly | Refused |
| LocalOnly (uploading) | Refused |
| LocalOnly (queued uploaded) | MediaStore delete, set localPresent=false |
| LocalOnly (other queued) | MediaStore delete, hard-delete record |
| Synced | MediaStore delete, set localPresent=false |

## deleteCloudMode()

**File:** `gallery/DeletionEngine.kt:134-153`

| Item Type | Action |
|-----------|--------|
| LocalOnly | Refused |
| CloudOnly/Synced (uploading) | Refused |
| CloudOnly/Synced (permanently_failed) | Refused |
| CloudOnly/Synced (uploaded) | Delete B2 objects, soft-delete in DB |

## deleteMergedMode()

**File:** `gallery/DeletionEngine.kt:155-204`

For `Synced` items: attempts both local and cloud deletion.

| Cloud Result | Local Result | Final Action |
|-------------|--------------|-------------|
| Success | Success | Hard-delete DB record |
| Success | Failure | Set localPresent=false, return Failed |
| Failure | Success | Set localPresent=false, return Failed |
| Failure | Failure | Return Failed (no partial) |

## deleteCloudObjects()

**File:** `gallery/DeletionEngine.kt:207-224`

- Deletes photo path and thumbnail path in parallel via `async`/`awaitAll`
- Handles empty paths as success
- Any failure → `Result.failure`

## collectLocalUris()

**File:** `gallery/DeletionEngine.kt:76-95`

Collects URIs for batch MediaStore delete:
- Cloud view: no local URIs
- Local/Merged: includes LocalOnly and Synced items
- Skips items currently uploading
- Merged view skips permanently_failed items

## MediaStoreDeleteLauncher

**File:** `gallery/DeletionEngine.kt:12-14`

```kotlin
fun interface MediaStoreDeleteLauncher {
    suspend fun launch(uris: List<Uri>): Boolean
}
```

Implemented in `GalleryActivity` using `ActivityResultContracts.StartIntentSenderForResult()`.
