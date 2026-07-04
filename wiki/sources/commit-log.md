# Commit Log

Full chronological commit history with decisions and file references.

## Initial Setup

| Commit | Date | Message | Key Files |
|--------|------|---------|-----------|
| `1ce9d06` | 2026-05-10 | Initial commit | Project skeleton |
| `2393a56` | 2026-05-10 | Renamed app id to com.hriyaan.photostorage | `build.gradle.kts` |
| `d5927ca` | 2026-05-16 | Add Claude Code CI/CD wrapper | `.github/workflows/`, `scripts/`, `.claude/CLAUDE.md` |
| `d2f1b6d` | 2026-05-16 | fix: resolve issue #1 | AI-generated fix |
| `2872d41` | 2026-05-16 | Enable show_full_output in action | CI debugging |
| `4a93e0b` | 2026-05-16 | Fixed max turns for initial fix | CI config |

## Phase 2: Auto Upload

| Commit | Date | Message | Key Files |
|--------|------|---------|-----------|
| `a1d590a` | 2026-05-16 | Migrate uploads schema to v2 | `data/UploadDatabase.kt`, `data/UploadDao.kt` |
| `5861eb3` | 2026-05-16 | Task 11: PrefsStore Phase 2 extensions | `data/PrefsStore.kt` |
| `27c5c7d` | 2026-05-16 | Task 12: Notification channels | `notification/` |
| `d35620c` | 2026-05-16 | Task 13: UploadForegroundService | `service/UploadForegroundService.kt` |
| `b75a629` | 2026-05-16 | Task 14: UploadWorker | `worker/UploadWorker.kt` |
| `638184f` | 2026-05-16 | Tasks 15-17: Dedup, nightly scan, boot receiver | `dedup/`, `worker/NightlyScanWorker.kt`, `receiver/BootCompletedReceiver.kt` |
| `02713c4` | 2026-05-16 | Task 18: Phase 2 gallery UI | `ui/GalleryActivity.kt` |
| `588bccb` | 2026-05-16 | Task 19: Wire Phase 2 | `PhotoBackupApp.kt`, `MainActivity.kt` |
| `a8d8f10` | 2026-05-16 | **Merge PR #2: phase2-auto-upload** | |

## Phase 3: Gallery Views, Deletion, Index Sync

| Commit | Date | Message | Key Files |
|--------|------|---------|-----------|
| `81be1f3` | 2026-05-16 | Task 20: Schema v3 | `data/UploadDatabase.kt`, `data/UploadDao.kt` |
| `863cf48` | 2026-05-17 | Phase 3: Tasks 21-30 | `gallery/`, `worker/IndexSyncWorker.kt`, `recovery/`, `thumbnail/` |
| `88c787c` | 2026-05-17 | **Merge PR #3: phase3** | |

## Phase 4: Settings, Video, Sharing, Cost

| Commit | Date | Message | Key Files |
|--------|------|---------|-----------|
| `234b601` | 2026-05-17 | CI: Firebase distribution | `.github/workflows/`, `app/build.gradle.kts` |
| `ab48d1b` | 2026-05-17 | Phase 4: Tasks 31-42 | `ui/SettingsActivity.kt`, `media/`, `share/`, `cost/`, `worker/` |
| `ca8adf2` | 2026-05-17 | Back button on Settings | `ui/SettingsActivity.kt` |
| `17a41f3` | 2026-05-17 | Fix index sync + diagnostics | `worker/IndexSyncWorker.kt`, `data/FileLogger.kt` |
| `4ec94c3` | 2026-05-17 | Fix FileLogger directory | `data/FileLogger.kt` |

## Bug Fixes and Refinements

| Commit | Date | Message | Key Files |
|--------|------|---------|-----------|
| `1fe9026` | 2026-05-24 | Fix video upload | `media/MediaStoreScanner.kt`, `worker/InitialBackfillWorker.kt` |
| `ff0dbf8` | 2026-05-24 | Detail view with swipe | `ui/DetailActivity.kt`, `ui/DetailAdapter.kt` |
| `1f31d1e` | 2026-05-24 | Multi-file gallery sharing | `share/ShareGalleryService.kt`, `share/ShareGalleryHtmlGenerator.kt`, `data/ShareGalleryDao.kt` |
| `f23ad41` | 2026-05-24 | Date-range onboarding | `ui/FirstBackupActivity.kt`, `data/PrefsStore.kt` |
| `9fae59a` | 2026-05-24 | Folder selection | `ui/FirstBackupActivity.kt`, `data/PrefsStore.kt`, `data/MediaStoreQuery.kt` |
| `397e212` | 2026-05-25 | Inline video, manual upload | `ui/DetailAdapter.kt`, `ui/GalleryActivity.kt`, `service/UploadForegroundService.kt` |
| `29427e9` | 2026-05-25 | Firebase Crashlytics + default login | `PhotoBackupApp.kt`, `ui/OnboardingActivity.kt`, `media/MediaStoreScanner.kt` |
| `40aeb38` | 2026-05-25 | Fix video thumbnails | `thumbnail/VideoFrameFetcher.kt`, `ui/DetailAdapter.kt` |
| `6647cb8` | 2026-05-25 | Upload architecture doc | `docs/upload-architecture.md` |
| `23e7efb` | 2026-05-25 | Upload flow diagnostics + scope fixes | All layers — logging, time bounds, folder filters, queue clearing |
| `a392c5c` | 2026-05-25 | Fix Firebase distribution workflow | `.github/workflows/firebase-distribution.yml` |
| `38ba86b` | 2026-05-25 | Fix manual upload filters | `ui/GalleryActivity.kt`, `data/PrefsStore.kt` |
| `e0cc742` | 2026-05-25 | Fix onDestroy crash | `service/UploadForegroundService.kt` |
| `25f789f` | 2026-05-25 | Fix share link from Cloud view | `ui/ShareLinkDialog.kt` (GalleryRepository.findItemById) |
