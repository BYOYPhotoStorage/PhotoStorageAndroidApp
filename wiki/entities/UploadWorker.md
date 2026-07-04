# UploadWorker

Core upload orchestrator. Processes the pending upload queue sequentially.

**File:** `worker/UploadWorker.kt:31-404`

## Constructor

```kotlin
class UploadWorker(
    private val context: Context,
    private val uploadDao: UploadDao,
    private val s3Uploader: S3Uploader,
    private val thumbnailGen: ThumbnailGen,
    private val notificationManager: UploadNotificationManager
)
```

## processQueue()

**File:** `worker/UploadWorker.kt:42-133`

1. **Mode decision**: Ask `UploadModeGate` whether to proceed
2. **Filter queue**: Apply bucket filter if folders selected
3. **Update notifications**: Show progress, update foreground
4. **Process each item**: Update status to `uploading`, call `processSingle()`
5. **Final notifications**: Completion count, permanent failure count
6. **Update foreground**: Show remaining pending count

## processSingle()

**File:** `worker/UploadWorker.kt:135-140`

Routes to photo or video handler based on `record.mediaType`.

## processPhotoRecord()

**File:** `worker/UploadWorker.kt:142-208`

1. Parse URI from `record.localUri`
2. Open input stream from content resolver
3. Read bytes into memory
4. Upload photo to B2 (`image/jpeg`)
5. Generate WebP thumbnail (200x200)
6. Upload thumbnail to B2 (`image/webp`)
7. Update DB with paths and `uploadedAt`

## processVideoRecord()

**File:** `worker/UploadWorker.kt:210-303`

1. Determine compression need (quality mode + duration)
2. If compressing: transcode via `Transcoder`
3. Upload video file (original or compressed)
4. Generate thumbnail from video frame
5. Upload thumbnail
6. Update DB with `compressed` flag

## markFailed()

**File:** `worker/UploadWorker.kt:375-389`

- Increments `retryCount`
- If >= 5: status → `permanently_failed`
- Else: computes `nextRetryAt` with exponential backoff (`2^retryCount` minutes)
- Updates DB and invalidates gallery

## handleS3Exception()

**File:** `worker/UploadWorker.kt:305-319`

- Auth errors (`InvalidAccessKeyId`, `SignatureDoesNotMatch`, `AccessDenied`) → immediately `permanently_failed`
- Other S3 errors → `markFailed()` (retryable)
- Auth failures trigger auth failure notification

## Constants

```kotlin
const val QUALITY_ORIGINAL = "original"
const val QUALITY_COMPRESSED = "compressed"
const val QUALITY_DURATION_BASED = "duration_based"

val AUTH_ERROR_CODES = setOf(
    "InvalidAccessKeyId",
    "SignatureDoesNotMatch",
    "AccessDenied"
)
```
