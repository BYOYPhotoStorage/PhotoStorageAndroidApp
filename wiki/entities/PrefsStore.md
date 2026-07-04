# PrefsStore

Encrypted preferences wrapper using `EncryptedSharedPreferences`.

**File:** `data/PrefsStore.kt:8-427`

## Encryption

```kotlin
EncryptedSharedPreferences.create(
    context,
    "b2_credentials",
    MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build(),
    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
)
```

## Preference Keys

| Category | Key | Type | Default |
|----------|-----|------|---------|
| **Credentials** | `key_id` | String | null |
| | `application_key` | String | null |
| | `bucket_name` | String | null |
| **Upload** | `auto_upload_enabled` | Boolean | false |
| | `wifi_only_uploads` | Boolean | false |
| | `last_scan_timestamp` | Long | 0L |
| | `upload_mode` | String | "immediate" |
| | `videos_enabled` | Boolean | false |
| **Video** | `video_quality_mode` | String | "duration_based" |
| | `video_duration_threshold_minutes` | Int | 2 |
| | `video_target_resolution` | String | "720p" |
| **Gallery** | `gallery_view_mode` | String | "merged" |
| **Backup scope** | `first_backup_since` | Long | 0L (migrated from string) |
| | `first_backup_scope` | String | "all" (legacy) |
| | `selected_bucket_ids` | StringSet | empty |
| **Index** | `last_synced_index_hash` | String | null |
| | `last_index_sync_at` | Long | null |
| | `recovery_flow_completed` | Boolean | false |
| | `first_backup_flow_completed` | Boolean | false |
| **Local delete** | `local_delete_strategy` | String | "never" |
| | `local_delete_days` | Int | 30 |
| | `local_delete_count` | Int | 100 |
| | `local_delete_suppress_until` | Long | null |
| | `last_local_delete_run_at` | Long | null |
| | `local_delete_dismiss_streak` | Int | 0 |
| **Cost** | `cost_dashboard_egress_bytes_month` | Long | 0L |
| | `cost_dashboard_egress_month_anchor` | Long | 0L |
| **Diagnostics** | `diagnostics_enabled` | Boolean | false |
| | `diagnostics_started_at` | Long | 0L |

## Migration

**File:** `data/PrefsStore.kt:116-139`

`getFirstBackupSince()` migrates from old string-based scope:
- `FIRST_BACKUP_SCOPE_ALL` → 0L
- `FIRST_BACKUP_SCOPE_TODAY` → `System.currentTimeMillis()`
- Writes migrated value back to preferences

## Validation

Most setters validate inputs:
- `setVideoDurationThresholdMinutes`: coerces to 1-60
- `setLocalDeleteDays`: coerces to 1-365
- `setLocalDeleteCount`: coerces to 1-10_000
- `setGalleryViewMode`: validates against `VALID_MODES`

## Egress Month Tracking

**File:** `data/PrefsStore.kt:274-298`

`setEgressBytesMonth()` checks if month changed (via `sameMonth()` using Calendar). If new month, resets counter and updates anchor.

## Change Listener

```kotlin
fun registerOnChangedListener(listener: SharedPreferences.OnSharedPreferenceChangeListener)
fun unregisterOnChangedListener(listener: SharedPreferences.OnSharedPreferenceChangeListener)
```

Used by `UploadForegroundService` to react to `videos_enabled` changes.
