# S3Uploader

B2 cloud storage operations via AWS S3-compatible API.

**File:** `b2/S3Uploader.kt:20-114`

## Constructor

```kotlin
class S3Uploader(
    private val client: S3Client,
    private val bucket: String
)
```

## Methods

### validateCredentials()

**File:** `b2/S3Uploader.kt:25-28`

Lists B2 buckets. Returns `Result.success(Unit)` on success, `Result.failure` on error.

### upload()

**File:** `b2/S3Uploader.kt:30-45`

```kotlin
suspend fun upload(
    key: String,
    contentType: String,
    contentLength: Long,
    body: ByteStream
): Result<Unit>
```

Uses `PutObjectRequest` with bucket, key, content type, and length.

### deleteObject()

**File:** `b2/S3Uploader.kt:47-59`

```kotlin
suspend fun deleteObject(path: String): Result<Unit>
```

- Runs on `Dispatchers.IO`
- Catches `NoSuchKey` and `NotFound` as success (idempotent)

### headObject()

**File:** `b2/S3Uploader.kt:61-75`

```kotlin
suspend fun headObject(path: String): Result<Boolean>
```

- Returns `true` if object exists
- Returns `false` if `NotFound` or `NoSuchKey`

### downloadObject()

**File:** `b2/S3Uploader.kt:77-90`

```kotlin
suspend fun downloadObject(path: String, dest: File): Result<Unit>
```

- Downloads via `GetObjectRequest`
- Uses `response.body.writeToFile(dest)`
- Deletes partial file on failure

### presignGetUrl()

**File:** `b2/S3Uploader.kt:92-104`

```kotlin
suspend fun presignGetUrl(path: String, ttlSeconds: Long): Result<String>
```

- Validates TTL in range `[60, 604800]` (1 min to 7 days)
- Uses `client.presignGetObject(request, ttlSeconds.seconds)`
- Returns presigned URL string

### close()

**File:** `b2/S3Uploader.kt:106-108`

Closes the underlying `S3Client`.

## TTL Constants

```kotlin
private const val MIN_PRESIGN_TTL_SECONDS = 60L
private const val MAX_PRESIGN_TTL_SECONDS = 7L * 86_400L  // 7 days
```
