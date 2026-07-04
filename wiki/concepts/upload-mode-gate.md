# Upload Mode Gate

Controls when uploads actually happen based on user preference and network conditions.

## Modes

**File:** `worker/UploadModeGate.kt:10-72`

| Mode | Key | Behavior |
|------|-----|----------|
| Immediate | `immediate` | Upload right away (respects Wi-Fi-only) |
| Scheduled | `scheduled` | Only during nightly window (2-3 AM) |
| Hybrid | `hybrid` | Upload immediately on Wi-Fi, defer on mobile |

## Decision Logic

**File:** `worker/UploadModeGate.kt:20-42`

```
immediate mode:
  if wifiOnly && !unmetered → Defer("Waiting for Wi-Fi")
  else → UploadNow

scheduled mode:
  if in nightly window → UploadNow
  else → Defer("Scheduled batch only", nextNightlyWindow)

hybrid mode:
  if unmetered → UploadNow
  else → Defer("Waiting for Wi-Fi")
```

## Wi-Fi Detection

**File:** `worker/UploadModeGate.kt:44-50`

Uses `ConnectivityManager` with `NetworkCapabilities.NET_CAPABILITY_NOT_METERED`:
- Returns true on most Wi-Fi networks
- Returns false on cellular
- Returns false if VPN or unknown network type

## Nightly Window

**File:** `worker/UploadModeGate.kt:52-62`

- Scheduled mode considers "nightly" as 2:00-3:59 AM local time
- `isInNightlyWindow()` checks `Calendar.HOUR_OF_DAY in 2..3`
- Next window calculated as next day at 2:00 AM

## Integration

**File:** `worker/UploadWorker.kt:42-60`

- `UploadWorker.processQueue()` asks `UploadModeGate` for decision before processing
- If deferred: updates foreground notification with reason, returns early
- If `scheduled` mode and already in nightly window: bypasses gate (allows upload)
