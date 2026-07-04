# Index Sync and Recovery

The app's SQLite database (upload index) is backed up to B2 nightly. This enables recovery when switching devices or after data loss.

## Index Sync (Backup)

**File:** `worker/IndexSyncWorker.kt:17-100`

### Flow

1. Copy `uploads.db` to temp file in cache dir
2. Compute SHA-256 of temp file
3. If hash matches `lastSyncedIndexHash` → skip (no changes)
4. Upload temp file bytes to B2 at `index/photo-storage-index.sqlite`
5. Store new hash and timestamp in PrefsStore

### Scheduling

**File:** `worker/IndexSyncScheduler.kt:16-74`

- Periodic work: daily at 03:00 local time
- One-shot: `runNow()` for manual trigger from Settings
- Network constraints: respects Wi-Fi-only setting
- Exponential backoff: 30 minutes

## Index Recovery

**File:** `recovery/IndexRecoveryService.kt:18-137`

### When Triggered

**File:** `MainActivity.kt:22-24`

- On app launch: if credentials exist AND no index sync timestamp AND recovery not completed → show `IndexRecoveryActivity`

### Recovery Flow

**File:** `recovery/IndexRecoveryActivity.kt:26-247`

1. **Check for remote index**: `HEAD` request on B2 for `index/photo-storage-index.sqlite`
2. **If found**: Show restore option with last modified date
3. **If not found**: Skip to catch-up prompt
4. **Restore**: Download to temp, validate, copy over local DB
5. **Validation**: Check for `uploads` table, verify schema version ≤ app version
6. **Catch-up**: After restore, offer catch-up scan from last uploaded date, full rescan, or skip

### Reconcile Local Present

**File:** `recovery/IndexRecoveryService.kt:69-108`

After restore, checks which cloud-backed photos still exist locally:
- Queries MediaStore for all photos
- Matches by `(filename, size, dateTaken)`
- Sets `localPresent = true` for found, `false` for not found

### Validation Errors

**File:** `recovery/IndexRecoveryService.kt:110-136`

| Error | Handling |
|-------|----------|
| Missing uploads table | Reject, start fresh |
| Schema version > app version | `IndexTooNewException`, reject, start fresh |
| Download failure | Retry with `Result.retry()` |

## Overflow Menu

**File:** `ui/GalleryActivity.kt:262-278`

- "Backup index now" → `IndexSyncScheduler.runNow()`
- "Restore index" → `IndexRecoveryActivity` with force restore prompt
