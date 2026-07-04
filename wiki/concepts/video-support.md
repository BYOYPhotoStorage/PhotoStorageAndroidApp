# Video Support

Video support was added in Phase 4. It includes MediaStore scanning, transcoding, thumbnail generation, and inline playback.

## Enabling Video Support

**File:** `data/PrefsStore.kt:160-166`

- `videos_enabled` boolean preference, default `false`
- Requires `READ_MEDIA_VIDEO` permission (separate from `READ_MEDIA_IMAGES`)
- Permission requested when user toggles videos on in onboarding or settings

## Video Scanning

**File:** `media/MediaStoreScanner.kt:79-154`

- Queries `MediaStore.Video.Media.EXTERNAL_CONTENT_URI`
- Collects: `_ID`, `DISPLAY_NAME`, `SIZE`, `DATE_TAKEN`, `DATE_ADDED`, `DURATION`, `BUCKET_ID`
- Falls back from `DATE_TAKEN` to `DATE_ADDED * 1000` (seconds → ms)
- Skips items with `size == 0`
- Returns `MediaItem` with `mediaType = MediaType.VIDEO` and `durationMs`

## Video Upload Pipeline

**File:** `worker/UploadWorker.kt:210-303`

### Quality Mode Decision

**File:** `worker/UploadWorker.kt:220-229`

| Mode | Behavior |
|------|----------|
| `original` | Upload original file, no transcoding |
| `compressed` | Always transcode to target resolution |
| `duration_based` | Transcode only if duration > threshold (default 2 min) |

### Transcoding

**File:** `media/Transcoder.kt:32-165`

- Uses AndroidX Media3 Transformer (`Transformer.Builder`)
- Target resolutions: 720p (4 Mbps) or 1080p (8 Mbps)
- `Presentation.createForHeight(targetHeight)` for resolution scaling
- Codecs: H.264 video, AAC audio
- Output: MP4 container
- Disk space check: requires 120% of input size available
- Progress callback via `ProgressHolder` polling every 250ms
- Cancellation support via `suspendCancellableCoroutine`

### Upload

- Uploads either transcoded file or original copy (copied to temp file)
- Content type detection from extension: mp4, mov, webm, 3gp, mkv, avi
- Thumbnail generated from first video frame

## Video Thumbnails

**File:** `thumbnail/ThumbnailGen.kt:35-46`

- `createWebPThumbnailFromVideo(uri)` uses `MediaMetadataRetriever`
- Extracts frame at time 0 with `OPTION_CLOSEST_SYNC`
- Scales to 200x200 max, encodes as WebP lossy at quality 80

## Inline Playback

**File:** `ui/DetailAdapter.kt:59-167`

- Uses Android `VideoView` with `MediaController`
- Play button overlay for video items
- On tap: hides photo view, shows video view, loads URI, starts on `onPrepared`
- On completion or error: resets to photo view
- Cloud-only videos show "Video only available in cloud" toast

## Video Frame Fetcher for Coil

**File:** `thumbnail/VideoFrameFetcher.kt:20-60`

- Custom Coil `Fetcher.Factory<Uri>`
- Detects video URI via `contentResolver.getType()` (starts with `video/`)
- Extracts frame at 1 second via `MediaMetadataRetriever`
- Encodes as JPEG (quality 85) and returns as `SourceResult`
- Registered in both gallery and detail ImageLoaders
