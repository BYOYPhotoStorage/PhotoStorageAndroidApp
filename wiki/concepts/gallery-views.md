# Gallery Views

The gallery supports three view modes, each with distinct data sources and item semantics.

## View Modes

**File:** `gallery/GalleryViewMode.kt:3-12`

```kotlin
enum class GalleryViewMode(val key: String) {
    LOCAL("local"),
    CLOUD("cloud"),
    MERGED("merged");
}
```

Mode is persisted in `PrefsStore` and restored on app launch.

## GalleryItem Sealed Class

**File:** `gallery/GalleryItem.kt:7-47`

All items have: `id`, `dateTaken`, `filename`, `thumbnailSource`

| Variant | Description | ID Prefix |
|---------|-------------|-----------|
| `LocalOnly` | On device, not yet uploaded | `local:${uri}` |
| `CloudOnly` | Uploaded but deleted from device | `cloud:${record.id}` |
| `Synced` | On device AND uploaded | `synced:${record.id}` |

### ThumbnailSource

**File:** `gallery/GalleryItem.kt:43-46`

```kotlin
sealed class ThumbnailSource {
    data class LocalUri(val uri: Uri) : ThumbnailSource()
    data class B2Path(val path: String) : ThumbnailSource()
}
```

- Local photos use `LocalUri` (MediaStore content URI)
- Cloud-only items use `B2Path` (downloaded via Coil custom fetcher)

## Local View

**File:** `gallery/GalleryRepository.kt:60-81`

Data source: `MediaStore.Images` (+ Videos if enabled)
- Queries all local photos
- Looks up matching upload records by `(filename, size)`
- If record exists with queue status (`pending`, `uploading`, `failed`, `permanently_failed`), shows as `LocalOnly` with `queuedRecord`
- Otherwise plain `LocalOnly`

## Cloud View

**File:** `gallery/GalleryRepository.kt:83-113`

Data source: SQLite `uploads` table where `status = uploaded AND cloud_deleted_at IS NULL`
- Lists all cloud-backed photos
- If `localPresent = true`, tries to match with local MediaStore for local thumbnail
- Otherwise uses B2 thumbnail path

## Merged View

**File:** `gallery/GalleryRepository.kt:115-193`

The most complex view — union of local and cloud data:

1. Get all uploaded records from DB
2. Get all MediaStore photos
3. Match uploaded records to local photos by URI string or `(filename, size)`
4. For matches where `localPresent = true` → `Synced`
5. For matches where `localPresent = false` → `CloudOnly`
6. For uploaded records with no local match → `CloudOnly` (with B2 thumbnail)
7. For local photos not claimed by any upload → `LocalOnly`
8. Filter out local photos before `first_backup_since` timestamp

**Key invariant:** Each local photo appears at most once (claimed by upload or as `LocalOnly`).

## Caching

**File:** `gallery/GalleryRepository.kt:29-45`

- Per-mode cache: `Map<GalleryViewMode, List<GalleryItem>>`
- Synchronized access with `cacheLock`
- Invalidation via `MutableSharedFlow<Unit>` with `extraBufferCapacity = 16`
- `observe(mode)` emits cached value, then fresh load, then on each invalidation

## Selection Mode

**File:** `ui/GalleryActivity.kt:69-159`

- Long-press activates ActionMode (toolbar replacement)
- Tap toggles selection
- ActionMode shows count and enables actions:
  - **Upload** — only for LocalOnly items not already uploaded/pending
  - **Share Link** — only for non-LocalOnly items (must be cloud-backed)
  - **Delete** — context-aware based on current view mode
