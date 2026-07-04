# Notifications

Two notification channels manage all user-facing upload communication.

## Channels

**File:** `notification/NotificationChannels.kt:8-33`

| Channel ID | Name | Importance | Description |
|-----------|------|-----------|-------------|
| `upload_service` | Photo backup | LOW | Persistent foreground service notification |
| `upload_events` | Backup events | DEFAULT | Progress, completion, failure notifications |

Channels are created in `PhotoBackupApp.onCreate` via `UploadNotificationManager.ensureChannels()`.

## Notification Types

**File:** `notification/UploadNotificationManager.kt:15-107`

### Foreground Service Notification

- Shows "Photo backup is active" with pending count
- Ongoing, silent, no auto-cancel
- Updated after each upload and at queue start/end

### Progress Notification

- Shows current/total count with progress bar
- Low priority, auto-cancel
- Updated per item during queue processing

### Completion Notification

- "X photos uploaded"
- Auto-cancel

### Permanent Failure Notification

- "X photos could not be backed up. Tap to retry."
- Content intent opens `GalleryActivity`
- Auto-cancel

### Auth Failure Notification

- "Backup credentials expired. Tap to reconnect."
- Content intent opens `OnboardingActivity`
- Critical: no retry for auth failures

### Local Delete Notification

**File:** `worker/LocalDeleteWorker.kt:78-111`

- High priority (heads-up)
- Content intent opens `LocalDeleteReviewActivity`
- Delete intent (swipe away) triggers `DeleteIntentReceiver`

## Notification IDs

**File:** `notification/UploadNotificationManager.kt:100-106`

```kotlin
const val ID_FOREGROUND = 1
const val ID_PROGRESS = 2
const val ID_COMPLETION = 3
const val ID_PERMANENT_FAILURE = 4
const val ID_AUTH_FAILURE = 5
```

## Permission

`POST_NOTIFICATIONS` declared in manifest and requested at runtime on Android 13+ (Tiramisu).

**File:** `AndroidManifest.xml:10`, `ui/GalleryActivity.kt:325-332`
