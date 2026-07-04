# GalleryRepository

Repository for gallery data with per-mode caching and Flow-based observation.

**File:** `gallery/GalleryRepository.kt:18-316`

## Constructor

```kotlin
class GalleryRepository(
    private val context: Context,
    private val uploadDao: UploadDao,
    private val prefsStore: PrefsStore
)
```

## observe()

**File:** `gallery/GalleryRepository.kt:32-36`

```kotlin
fun observe(mode: GalleryViewMode): Flow<List<GalleryItem>> = flow {
    synchronized(cacheLock) { cache[mode] }?.let { emit(it) }
    emit(loadAndCache(mode))
    invalidations.collect { emit(loadAndCache(mode)) }
}.flowOn(Dispatchers.IO)
```

- Emits cached value first (if available)
- Then loads fresh data
- Then re-emits on each invalidation

## load()

**File:** `gallery/GalleryRepository.kt:38-40`

Synchronous load with `withContext(Dispatchers.IO)`.

## invalidate()

**File:** `gallery/GalleryRepository.kt:42-45`

```kotlin
fun invalidate() {
    synchronized(cacheLock) { cache.clear() }
    invalidations.tryEmit(Unit)
}
```

- Clears all mode caches
- Emits to shared flow, triggering re-load for all observers

## loadLocal()

**File:** `gallery/GalleryRepository.kt:60-81`

1. Query all MediaStore photos (and videos if enabled)
2. Filter by selected buckets
3. Look up upload records by `(filename, size)`
4. Map to `LocalOnly` items with optional `queuedRecord`

## loadCloud()

**File:** `gallery/GalleryRepository.kt:83-113`

1. Query `uploadDao.getCloudView()` (uploaded, not soft-deleted)
2. If any `localPresent = true`, query MediaStore for matching thumbnails
3. Map to `CloudOnly` items with appropriate thumbnail source

## loadMerged()

**File:** `gallery/GalleryRepository.kt:115-193`

Complex union logic:
1. Get all uploaded records
2. Get all MediaStore photos
3. Match uploaded to local by URI string or `(filename, size)`
4. Create `Synced` for matches with `localPresent = true`
5. Create `CloudOnly` for matches with `localPresent = false`
6. Create `CloudOnly` for unmatched uploads (use B2 thumbnail)
7. Create `LocalOnly` for unmatched local photos (respect `first_backup_since`)
8. Sort by `dateTaken` descending

## queryAllMediaStorePhotos()

**File:** `gallery/GalleryRepository.kt:195-298`

Queries both `MediaStore.Images` and `MediaStore.Video` (if enabled), filters by selected buckets, returns combined sorted list.

## findItemById() Extension

**File:** `ui/ShareLinkDialog.kt:135-141`

```kotlin
suspend fun GalleryRepository.findItemById(id: String): GalleryItem? {
    for (mode in GalleryViewMode.entries) {
        val item = load(mode).firstOrNull { it.id == id }
        if (item != null) return item
    }
    return null
}
```

Searches all view modes (critical fix for share links from Cloud view).
