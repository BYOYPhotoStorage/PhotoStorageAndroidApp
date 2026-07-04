# Settings

Consolidated settings screen covering all Phase 2-4 features.

## Architecture

**File:** `ui/SettingsActivity.kt:41-602`

- Single Activity with programmatic view binding (not ViewBinding)
- Sections grouped by functional area
- Conditional visibility and opacity based on auto-upload state

## Sections

### Backup

**File:** `ui/SettingsActivity.kt:112-133`

- **Auto-upload toggle**: Starts/stops foreground service and nightly scan
- **Wi-Fi only toggle**: Affects upload mode gate
- **Upload timing**: Immediate / Scheduled / Hybrid picker

### Backup Folders

**File:** `ui/SettingsActivity.kt:165-225`

- Shows selected folder count / total folders
- Dialog with multi-choice list of all MediaStore buckets
- Changing folders clears pending queue and invalidates gallery

### Videos

**File:** `ui/SettingsActivity.kt:227-324`

- **Enable videos toggle**: Requests `READ_MEDIA_VIDEO` permission
- **Quality mode**: Original / Compressed / Duration-based
- **Target resolution**: 720p / 1080p (visible when compressing)
- **Duration threshold**: SeekBar 1-60 minutes (visible for duration-based)

### Storage Management

**File:** `ui/SettingsActivity.kt:326-399`

- **Delete strategy**: Never / Immediate / After days / After count
- **Days input**: Visible for "after days" strategy
- **Count input**: Visible for "after count" strategy
- **Review now button**: Triggers immediate `LocalDeleteWorker` run

### Storage Cost

**File:** `ui/SettingsActivity.kt:401-405`

- Row opens `CostDashboardActivity`

### Index

**File:** `ui/SettingsActivity.kt:407-419`

- **Backup now**: Triggers `IndexSyncScheduler.runNow()`
- **Restore**: Opens `IndexRecoveryActivity` with force prompt

### Sharing

**File:** `ui/SettingsActivity.kt:430-446`

- Shows active share link count
- Opens `ActiveShareLinksActivity`

### Account

**File:** `ui/SettingsActivity.kt:449-468`

- **Re-enter credentials**: Opens OnboardingActivity
- **Sign out**: Clears credentials, stops service, returns to MainActivity

### Diagnostics

**File:** `ui/SettingsActivity.kt:471-572`

- **Diagnostics toggle**: Starts/stops FileLogger (15-min auto-stop)
- **Upload logs**: Uploads `logs/app.log` to B2
- **Clear logs**: Deletes local and cloud log files
- Status text shows remaining time when running

### About

**File:** `ui/SettingsActivity.kt:574-596`

- Version name and code
- B2 endpoint (derived from credentials)
- Link to GitHub repo

## Conditional UI

**File:** `ui/SettingsActivity.kt:96-110`

When auto-upload is disabled:
- Backup timing, folders, videos, delete strategy sections dimmed (alpha 0.4)
- Taps are no-ops (early return in click handlers)
