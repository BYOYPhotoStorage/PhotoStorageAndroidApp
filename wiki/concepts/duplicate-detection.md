# Duplicate Detection

Two-level deduplication prevents re-uploading the same photo/video.

## Fast Path: Filename + Size + Date

**File:** `dedup/DuplicateDetector.kt:23-29`

```kotlin
val existing = uploadDao.findByFilenameAndSize(photo.filename, photo.size)
if (existing != null && existing.dateTaken == photo.dateTakenMs) {
    return DuplicateResult.Duplicate("filename_size_date")
}
```

- Queries DB index `idx_filename_size` (composite index)
- Also checks `dateTaken` matches to avoid false positives from files with same name/size
- O(1) lookup via indexed query

## Hash Path: SHA-256

**File:** `dedup/DuplicateDetector.kt:42-59`

If fast path passes, compute content hash:

```kotlin
val digest = MessageDigest.getInstance("SHA-256")
val buffer = ByteArray(8192)
context.contentResolver.openInputStream(uri)?.use { stream ->
    while (stream.read(buffer).also { bytesRead = it } != -1) {
        digest.update(buffer, 0, bytesRead)
    }
}
```

- Streaming with 8KB buffer — no full file loaded into memory
- Queries `uploadDao.findBySha256(hash)` via `idx_sha256`
- Hex-encoded output (64 characters)

### Error Handling

- `IOException` → returns empty string (hash won't match anything)
- `SecurityException` → returns empty string
- Both are treated as "not duplicate" conservatively

## Result Type

**File:** `dedup/DuplicateDetector.kt:13-16`

```kotlin
sealed class DuplicateResult {
    object NotDuplicate : DuplicateResult()
    data class Duplicate(val reason: String) : DuplicateResult()
}
```

## Logging

Both paths log via FileLogger with structured format:
- Fast hit: `isDuplicate=true | reason=filename_size_date filename=X size=Y`
- Hash hit: `isDuplicate=true | reason=sha256 filename=X hash=...`
- Miss: `isDuplicate=false | filename=X size=Y`
