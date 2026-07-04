# MediaStoreScanner

Queries MediaStore for photos and videos with optional time and bucket filtering.

**File:** `media/MediaStoreScanner.kt:14-207`

## scanImages()

**File:** `media/MediaStoreScanner.kt:16-77`

Queries `MediaStore.Images.Media.EXTERNAL_CONTENT_URI`:

### Projection
- `_ID`, `DISPLAY_NAME`, `SIZE`, `DATE_TAKEN`, `DATE_ADDED`, `BUCKET_ID`

### Filtering
- `since`: filters by date column (default `DATE_ADDED`)
- `bucketIds`: filters by `BUCKET_ID IN (...)`
- Date column value adjustment: `DATE_TAKEN` uses ms, `DATE_ADDED` uses seconds (×1000)

### Returns
`List<MediaItem>` with `mediaType = MediaType.PHOTO`

## scanVideos()

**File:** `media/MediaStoreScanner.kt:79-154`

Queries `MediaStore.Video.Media.EXTERNAL_CONTENT_URI`:

### Projection
- `_ID`, `DISPLAY_NAME`, `SIZE`, `DATE_TAKEN`, `DATE_ADDED`, `DURATION`, `BUCKET_ID`

### Guards
- Returns empty if `videosEnabled = false`
- Returns empty if `READ_MEDIA_VIDEO` permission not granted

### Returns
`List<MediaItem>` with `mediaType = MediaType.VIDEO`, includes `durationMs`

## buildSelection()

**File:** `media/MediaStoreScanner.kt:156-174`

Combines `sinceClause` and `bucketClause` with `AND` if both present.

## sinceClause()

**File:** `media/MediaStoreScanner.kt:176-184`

- `DATE_TAKEN` column: value = `since.toString()` (milliseconds)
- `DATE_ADDED` column: value = `(since / 1000).toString()` (seconds)

## bucketClause()

**File:** `media/MediaStoreScanner.kt:186-195`

- Uses `BUCKET_ID IN (?,?,...)` with placeholder count matching bucket IDs
- Different column for images vs videos
