# Thumbnail Loading

Thumbnails are loaded via Coil with custom fetchers for different data sources.

## ImageLoader Configuration

### Gallery ImageLoader

**File:** `thumbnail/ThumbnailCacheFactory.kt:46-65`

```kotlin
ImageLoader.Builder(context)
    .diskCache { DiskCache.Builder().directory(thumbnailCacheDir).maxSizeBytes(200MB) }
    .memoryCache { MemoryCache.Builder(context).maxSizePercent(0.20) }
    .components {
        add(VideoFrameFetcher.Factory(context))
        add(B2ThumbnailFetcher.Factory(context, s3Uploader, egressRecorder))
    }
    .build()
```

### Detail ImageLoader

**File:** `ui/DetailActivity.kt:103-123`

- Separate 1GB disk cache for full-size images
- 30% memory cache
- Same custom fetchers registered

## Data Sources

### Local Photo Thumbnails

- Data: `Uri` (MediaStore content URI)
- Coil loads directly via content resolver
- No custom fetcher needed

### Cloud Photo Thumbnails

**File:** `thumbnail/B2ThumbnailFetcher.kt:18-69`

- Data: `ThumbnailSource.B2Path(path)`
- Custom `Fetcher.Factory<ThumbnailSource.B2Path>`
- Downloads from B2 on miss, stores in app cache with SHA-256 filename
- On hit: returns disk cached file
- Egress recorded via callback for cost tracking

### Video Frame Thumbnails

**File:** `thumbnail/VideoFrameFetcher.kt:20-60`

- Data: `Uri` (video content URI)
- Custom `Fetcher.Factory<Uri>` that returns null for non-video URIs
- Uses `MediaMetadataRetriever` to extract frame at 1 second
- Encodes as JPEG (quality 85)
- Returns as `SourceResult` with `DataSource.DISK`

## Thumbnail Generation

**File:** `thumbnail/ThumbnailGen.kt:12-100`

### Photo Thumbnails

- `contentResolver.loadThumbnail(uri, Size(200, 200), null)` — Android's built-in thumbnail
- Fallback: `BitmapFactory` with subsampling for large images
- Scale to max 200px dimension
- Encode as WebP lossy at quality 80
- Output: typically 20-40 KB

### Video Thumbnails

- `MediaMetadataRetriever.getFrameAtTime(0L, OPTION_CLOSEST_SYNC)`
- Scale to 200px max
- Encode as WebP lossy at quality 80

## Prefetching

**File:** `thumbnail/ThumbnailCacheFactory.kt:26-36`

- `prefetch(paths)` enqueues Coil requests for off-screen items
- Respects Wi-Fi-only setting: skips prefetch on metered networks
