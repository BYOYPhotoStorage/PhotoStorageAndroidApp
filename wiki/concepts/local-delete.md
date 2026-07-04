# Local Delete (Storage Management)

After photos are safely backed up to B2, the app can optionally delete local copies to free device storage.

## Delete Strategies

**File:** `data/PrefsStore.kt:207-225`

| Strategy | Behavior |
|----------|----------|
| `never` | Never delete local copies (default) |
| `immediate` | Delete as soon as uploaded |
| `after_days` | Delete after N days since upload (default 30) |
| `after_count` | Delete after N new uploads since last run (default 100) |

## Daily Worker

**File:** `worker/LocalDeleteWorker.kt:25-127`

- Runs daily at 19:00 via `LocalDeleteScheduler`
- Collects candidates based on strategy:
  - `immediate`: all uploaded items with `localPresent = 1`
  - `after_days`: uploaded before `(now - days * 86400000)`
  - `after_count`: oldest uploaded items where `countUploadsSince(lastRun) >= threshold`
- Marks candidates with `pendingLocalDelete = 1`
- Shows notification with count and total bytes

## User Review Flow

**File:** `ui/LocalDeleteReviewActivity.kt:35-198`

Tapping the notification opens `LocalDeleteReviewActivity`:

1. Shows list of pending delete items with thumbnails
2. Each item has a checkbox (default checked)
3. User can uncheck items to keep them
4. Confirm button triggers `MediaStore.createDeleteRequest()`
5. On approval: marks `localPresent = false`, clears `pendingLocalDelete`
6. On cancel: items remain pending (will be shown again)

## Dismiss Handling

**File:** `receiver/DeleteIntentReceiver.kt:8-20`

- Swiping away the notification triggers `DeleteIntentReceiver`
- Increments dismiss streak counter
- After 3 dismisses: suppresses notifications for 7 days
- Successful review resets streak

## Suppression

**File:** `worker/LocalDeleteWorker.kt:45-46`

- `getLocalDeleteSuppressUntil()` stores a timestamp
- Worker skips if `now < suppressUntil`

## Settings UI

**File:** `ui/SettingsActivity.kt:326-399`

- Strategy picker (4 options)
- Days input (visible only for `after_days`)
- Count input (visible only for `after_count`)
- "Review now" button to trigger immediate run
- Conditional visibility: sections hidden when not applicable
