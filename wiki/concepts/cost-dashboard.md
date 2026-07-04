# Cost Dashboard

Tracks B2 storage costs and egress usage.

## B2 Pricing

**File:** `cost/B2Pricing.kt:3-17`

```kotlin
const val STORAGE_PER_GB_PER_MONTH_USD = 0.006  // $0.006/GB/month
const val EGRESS_PER_GB_USD = 0.010              // $0.01/GB downloaded
```

Last updated: 2026-05-17

## Cost Calculation

**File:** `cost/CostDashboardService.kt:9-77`

### Storage Cost

- Query all uploaded records by media type
- Sum sizes for photos and videos separately
- `monthlyStorageCost = totalBytes / 1_000_000_000 * 0.006`

### Egress Tracking

- Egress bytes recorded in `PrefsStore` with month anchor
- `setEgressBytesMonth()` checks if month changed, resets counter
- `sameMonth()` compares year and month via Calendar

### Year Breakdown

- Groups uploaded records by year (from `dateTaken`)
- Shows count and bytes per year for last 5 years
- Separates photo and video counts

## Dashboard UI

**File:** `ui/CostDashboardActivity.kt:20-143`

### Layout

- Total items and storage cost (header)
- Photos row: count, bytes, cost
- Videos row: count, bytes, cost
- Pending row: count, bytes
- Failed row: permanently failed count
- By year section: collapsible list of yearly breakdowns
- Egress row: monthly egress cost (if tracked)
- Footnote: pricing last updated date

### Byte Formatting

Custom binary prefix formatter (1024-based):
- B, KiB, MiB, GiB, TiB, PiB, EiB
- One decimal place precision

**File:** `ui/CostDashboardActivity.kt:123-136`

### Egress Recording

Egress is recorded via callback passed to `ThumbnailCacheFactory`:

**File:** `PhotoBackupApp.kt:81-83`

```kotlin
egressRecorder = { bytes ->
    prefsStore.setEgressBytesMonth(prefsStore.getEgressBytesMonth() + bytes)
}
```

Every B2 thumbnail download adds its byte count to monthly egress.
