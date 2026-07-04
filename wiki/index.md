# PhotoStorage Wiki Index

Catalog of all knowledge graph pages for the PhotoStorage Android app.

## Overview

- [[overview]] — High-level architecture, app flow, and technology stack
- [[synthesis]] — Cross-cutting patterns, design decisions, and evolution notes
- [[libraries]] — All third-party dependencies with versions and purposes

## Concepts (by domain)

### Upload Pipeline
- [[upload-architecture]] — End-to-end upload flow: discovery, dedup, queue, upload, retry
- [[upload-mode-gate]] — Upload timing modes (immediate, scheduled, hybrid) and Wi-Fi gating
- [[duplicate-detection]] — Two-level dedup: filename+size+date then SHA-256 hash
- [[notifications]] — Notification channels and user-facing upload progress/completion/failure

### Gallery & Views
- [[gallery-views]] — Local, Cloud, and Merged view modes with item state model
- [[deletion-semantics]] — Per-view delete behavior across local MediaStore and B2 cloud
- [[thumbnail-loading]] — Coil-based thumbnail fetching with B2 fetcher and video frame extraction

### Data & Storage
- [[database-schema]] — SQLite schema evolution (v1→v6), tables, indexes
- [[prefs-store]] — EncryptedSharedPreferences keys and migration patterns
- [[index-sync-recovery]] — Nightly index backup to B2 and device migration recovery flow

### Sharing
- [[share-links]] — Single-item and multi-item gallery sharing via presigned B2 URLs

### Video
- [[video-support]] — Video scanning, transcoding with Media3 Transformer, upload pipeline

### Storage Management
- [[local-delete]] — Post-upload local deletion strategies with user review flow
- [[cost-dashboard]] — B2 cost estimation from stored bytes and egress tracking

### Onboarding
- [[onboarding-flow]] — Credential setup, first-backup scope selection, folder filtering

## Entities (key classes)

### Core Application
- [[PhotoBackupApp]] — Application singleton, dependency wiring, lifecycle init
- [[MainActivity]] — Entry point routing: onboarding → recovery → first-backup → gallery

### Upload Pipeline
- [[UploadWorker]] — Queue processing, retry logic, photo/video upload orchestration
- [[UploadForegroundService]] — ContentObserver, debounced scan, foreground service
- [[NightlyScanWorker]] — Periodic full MediaStore scan and enqueue
- [[InitialBackfillWorker]] — First-time bulk photo/video enqueue

### Gallery
- [[GalleryRepository]] — Per-mode caching, Flow-based observation, merged view construction
- [[GalleryActivity]] — Grid UI, selection mode, view mode toggles, status bar
- [[DeletionEngine]] — Per-mode deletion with MediaStore delete launcher

### Cloud Storage
- [[S3Uploader]] — B2 S3 API wrapper: upload, download, delete, presign
- [[S3ClientFactory]] — AWS S3 client creation with StaticCredentialsProvider
- [[S3KeyBuilder]] — Date-based key generation for photos/thumbnails/videos

### Data Layer
- [[UploadDao]] — All database operations for uploads table
- [[UploadDatabase]] — SQLiteOpenHelper with schema v6 and onUpgrade (drop/recreate)
- [[PrefsStore]] — EncryptedSharedPreferences wrapper with 30+ keys
- [[MediaStoreScanner]] — Images and videos query with bucket/time filtering
- [[DuplicateDetector]] — Streaming SHA-256 with 8KB buffer

### Workers
- [[IndexSyncWorker]] — Database backup to B2 with hash-gated dedup
- [[IndexSyncScheduler]] — Daily 3am periodic work scheduling
- [[SoftDeleteCleanupWorker]] — 24h grace period then hard delete
- [[LocalDeleteWorker]] — Daily deletion candidate collection and notification
- [[LocalDeleteScheduler]] — 7pm daily scheduling

### UI Screens
- [[OnboardingActivity]] — B2 credential input with validation and default login helper
- [[FirstBackupActivity]] — Multi-step flow: enable, scope, folders, videos
- [[SettingsActivity]] — All app settings with conditional section visibility
- [[DetailActivity]] — ViewPager2 full-image/video browsing with swipe
- [[CostDashboardActivity]] — Storage cost breakdown by year
- [[ActiveShareLinksActivity]] — List of active share links with expiry
- [[LocalDeleteReviewActivity]] — Checkbox review before MediaStore deletion
- [[ShareLinkDialog]] — TTL selection and single/multi share creation

### Share
- [[ShareLinkService]] — Presigned URL creation for single items
- [[ShareGalleryService]] — HTML gallery generation and upload to B2
- [[ShareGalleryHtmlGenerator]] — Template injection with JSON data

### Thumbnails
- [[ThumbnailGen]] — WebP thumbnail creation from photos and video frames
- [[B2ThumbnailFetcher]] — Coil Fetcher for cloud thumbnails with disk cache
- [[VideoFrameFetcher]] — Coil Fetcher extracting video frames via MediaMetadataRetriever
- [[ThumbnailCacheFactory]] — ImageLoader builder with memory+disk cache

## Sources

- [[commit-log]] — Full chronological commit history with decisions and code references
