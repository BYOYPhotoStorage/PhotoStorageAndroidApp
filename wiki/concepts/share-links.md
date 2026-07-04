# Share Links

Two sharing mechanisms: single-item presigned URLs and multi-item HTML galleries.

## Single-Item Share Links

**File:** `share/ShareLinkService.kt:8-47`

### Flow

1. User selects one cloud-backed item in gallery
2. `ShareLinkService.createLink()`:
   - Extracts `uploadRecord.photoB2Path` from `CloudOnly` or `Synced` item
   - Generates presigned GET URL via `S3Uploader.presignGetUrl(path, ttl.seconds)`
   - Inserts record into `share_links` table with expiry
3. URL is copied to clipboard and shown in share chooser

### TTL Options

**File:** `share/ShareLinkTtl.kt:5-11`

| Option | Duration | Label |
|--------|----------|-------|
| ONE_HOUR | 3,600 seconds | 1 hour |
| ONE_DAY | 86,400 seconds | 1 day |
| ONE_WEEK | 604,800 seconds | 1 week |

### Active Links Management

**File:** `ui/ActiveShareLinksActivity.kt:28-124`

- Lists all non-expired links with filename, creation date, expiry
- Shows expired links dimmed (alpha 0.5)
- Copy URL or open in browser
- Links are not deletable (they auto-expire)

## Multi-Item Gallery Share

**File:** `share/ShareGalleryService.kt:13-99`

### Flow

1. User selects multiple cloud-backed items in gallery
2. `ShareGalleryService.createGalleryLink()`:
   - Filters out `LocalOnly` items
   - Generates presigned URLs for each item's photo AND thumbnail
   - Calls `ShareGalleryHtmlGenerator.generate()` to inject JSON into HTML template
   - Uploads HTML file to B2
   - Generates presigned URL for the HTML file
   - Stores record in `share_galleries` table

### HTML Template

**File:** `assets/share_gallery_template.html`

- Self-contained HTML with embedded CSS and JavaScript
- Receives gallery data as JSON array injected at `{{GALLERY_DATA}}` placeholder
- Supports full-view lightbox, item selection, bulk download
- Layout: responsive grid with thumbnails, click to view full size

### Data Structure

**File:** `share/ShareGalleryHtmlGenerator.kt:36-41`

```kotlin
data class GalleryShareItem(
    val filename: String,
    val mediaType: String,  // "photo" or "video"
    val thumbnailUrl: String,
    val fullUrl: String
)
```

### Presigned URL Constraints

**File:** `b2/S3Uploader.kt:92-104`

- Minimum TTL: 60 seconds
- Maximum TTL: 7 days (604,800 seconds)
- Invalid range returns `Result.failure(IllegalArgumentException)`
