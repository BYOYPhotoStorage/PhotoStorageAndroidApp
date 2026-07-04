# Onboarding Flow

Multi-step flow for new users to configure the app.

## Entry Points

**File:** `MainActivity.kt:18-33`

```
!hasCredentials() → OnboardingActivity
hasCredentials && !recoveryDone → IndexRecoveryActivity
hasCredentials && !firstBackupDone → FirstBackupActivity
else → GalleryActivity
```

## Credential Setup

**File:** `ui/OnboardingActivity.kt:23-107`

### Input

- Key ID (B2 application key ID)
- Application Key (B2 secret)
- Bucket Name

### Validation

1. All fields non-empty
2. Create S3 client with credentials
3. Call `S3Uploader.validateCredentials()` (lists buckets)
4. On success: save to `PrefsStore`, go to Gallery
5. On failure: show specific error based on exception type

### Error Mapping

**File:** `ui/OnboardingActivity.kt:89-101`

| Exception | User Message |
|-----------|-------------|
| `NoSuchBucket` | Bucket not found |
| `InvalidAccessKeyId` | Invalid key ID |
| `SignatureDoesNotMatch` | Invalid app key |
| `IOException` | Network error |
| Other | Generic with class name |

### Default Login Helper

**File:** `ui/OnboardingActivity.kt:39-43`

- Hidden button for testing: pre-fills Kevin's B2 credentials
- Added in commit `29427e9` for faster development testing

## First Backup Flow

**File:** `ui/FirstBackupActivity.kt:42-343`

### Steps

| Step | Description | UI |
|------|-------------|-----|
| ENABLE | Ask to enable auto-upload | Two buttons: Enable / Skip |
| SCOPE | Choose backup scope | Radio group: New only, 2 weeks, 4 weeks, All, Custom date |
| FOLDERS | Select photo folders | Checkbox list of MediaStore buckets |
| VIDEOS | Enable video backup | Toggle + permission request |
| DONE | Commit and finish | — |

### Scope Options

**File:** `ui/FirstBackupActivity.kt:285-296`

| Option | `first_backup_since` Value |
|--------|---------------------------|
| New only | `System.currentTimeMillis()` |
| Last 2 weeks | `now - 14 days` |
| Last 4 weeks | `now - 28 days` |
| All history | `0L` |
| Custom date | DatePicker result |

### Folder Selection

**File:** `ui/FirstBackupActivity.kt:233-260`

- Queries all photo folders from MediaStore
- All folders selected by default
- User can uncheck individual folders
- Stored as `Set<String>` of `bucket_id`s in PrefsStore

### Commit

**File:** `ui/FirstBackupActivity.kt:285-343`

1. Save all preferences to PrefsStore
2. If enabled with scope == all: enqueue `InitialBackfillWorker`
3. If enabled with scope > now: enqueue `InitialBackfillWorker` with since timestamp
4. If enabled: start `UploadForegroundService`
5. Mark first backup flow complete
