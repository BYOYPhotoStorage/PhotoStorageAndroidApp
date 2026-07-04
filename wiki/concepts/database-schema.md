# Database Schema

SQLite database managed via `SQLiteOpenHelper` (not Room). Schema version 6.

## uploads Table

**File:** `data/UploadDatabase.kt:27-52`

| Column | Type | Default | Description |
|--------|------|---------|-------------|
| `id` | INTEGER PK AI | auto | Primary key |
| `local_uri` | TEXT NOT NULL | — | MediaStore content URI |
| `filename` | TEXT NOT NULL | — | Original filename |
| `size` | INTEGER NOT NULL | — | File size in bytes |
| `date_taken` | INTEGER NOT NULL | — | Timestamp (ms since epoch) |
| `photo_b2_path` | TEXT | null | B2 key for full photo/video |
| `thumbnail_b2_path` | TEXT | null | B2 key for WebP thumbnail |
| `status` | TEXT NOT NULL | 'pending' | See status values below |
| `uploaded_at` | INTEGER | null | Upload completion timestamp |
| `retry_count` | INTEGER NOT NULL | 0 | Failed retry count |
| `next_retry_at` | INTEGER | null | Next retry timestamp |
| `sha256` | TEXT | null | Content hash for dedup |
| `created_at` | INTEGER NOT NULL | 0 | Record creation timestamp |
| `local_present` | INTEGER NOT NULL | 1 | Boolean: file still on device |
| `cloud_deleted_at` | INTEGER | null | Soft delete timestamp |
| `media_type` | TEXT NOT NULL | 'photo' | 'photo' or 'video' |
| `original_path_b2` | TEXT | null | Original video path if compressed |
| `pending_local_delete` | INTEGER NOT NULL | 0 | Flagged for local deletion |
| `compressed` | INTEGER NOT NULL | 0 | Video was transcoded |
| `bucket_id` | TEXT | null | MediaStore bucket/folder ID |

### Status Values

**File:** `data/UploadDao.kt:31-36`

| Status | Meaning |
|--------|---------|
| `pending` | Waiting to be uploaded |
| `uploading` | Currently being processed |
| `uploaded` | Successfully uploaded to B2 |
| `failed` | Failed, will retry |
| `permanently_failed` | Failed after max retries or auth error |
| `cloud_deleted` | Soft-deleted from cloud |

### Indexes

**File:** `data/UploadDatabase.kt:53-58`

```sql
CREATE INDEX idx_status ON uploads(status);
CREATE INDEX idx_filename_size ON uploads(filename, size);
CREATE INDEX idx_sha256 ON uploads(sha256);
CREATE INDEX idx_cloud_deleted_at ON uploads(cloud_deleted_at);
CREATE INDEX idx_date_taken ON uploads(date_taken);
CREATE INDEX idx_media_type ON uploads(media_type);
CREATE INDEX idx_pending_local_delete ON uploads(pending_local_delete);
```

## share_links Table

**File:** `data/UploadDatabase.kt:61-72`

| Column | Type | Description |
|--------|------|-------------|
| `id` | INTEGER PK AI | Primary key |
| `upload_id` | INTEGER NOT NULL | Reference to uploads.id |
| `photo_b2_path` | TEXT NOT NULL | B2 path for presigned URL |
| `url` | TEXT NOT NULL | Presigned share URL |
| `created_at` | INTEGER NOT NULL | Creation timestamp |
| `expires_at` | INTEGER NOT NULL | Expiry timestamp |

### Indexes

- `idx_share_links_expires_at`
- `idx_share_links_upload_id`

## share_galleries Table

**File:** `data/UploadDatabase.kt:76-87`

| Column | Type | Description |
|--------|------|-------------|
| `id` | INTEGER PK AI | Primary key |
| `html_b2_path` | TEXT NOT NULL | B2 key for HTML gallery file |
| `url` | TEXT NOT NULL | Presigned URL to HTML file |
| `item_count` | INTEGER NOT NULL | Number of items in gallery |
| `created_at` | INTEGER NOT NULL | Creation timestamp |
| `expires_at` | INTEGER NOT NULL | Expiry timestamp |

### Indexes

- `idx_share_galleries_expires_at`

## Schema Evolution

**File:** `data/UploadDatabase.kt:91-96`

Current strategy: `onUpgrade` drops all tables and recreates. This is acceptable during pre-production development but would need migration scripts for production.

| Version | Key Changes |
|---------|-------------|
| 1 | Initial uploads table |
| 2 | +retry_count, next_retry_at, sha256, created_at |
| 3 | +local_present, cloud_deleted_at |
| 4 | +media_type, original_path_b2, pending_local_delete, compressed |
| 5 | +share_galleries table |
| 6 | +bucket_id |
