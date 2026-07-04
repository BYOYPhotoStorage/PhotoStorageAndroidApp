# Libraries & Dependencies

All third-party dependencies declared in `gradle/libs.versions.toml` and `app/build.gradle.kts`.

## AndroidX Core

| Library | Version | Purpose |
|---------|---------|---------|
| `androidx.appcompat:appcompat` | 1.6.1 | AppCompat support, backward-compatible UI |
| `com.google.android.material:material` | 1.11.0 | Material Design components (SwitchMaterial, MaterialToolbar) |
| `androidx.recyclerview:recyclerview` | 1.3.2 | Gallery grid list |
| `androidx.viewpager2:viewpager2` | 1.1.0 | Detail view swipe navigation |
| `androidx.activity:activity-ktx` | 1.9.0 | ActivityResultContracts, registerForActivityResult |
| `androidx.lifecycle:lifecycle-runtime-ktx` | 2.8.4 | lifecycleScope, repeatOnLifecycle |

**Files:** `gradle/libs.versions.toml:4-9`, `app/build.gradle.kts:69-74`

## Cloud Storage

| Library | Version | Purpose |
|---------|---------|---------|
| `aws.sdk.kotlin:s3` | 1.6.46 | AWS S3 SDK for Kotlin — upload, download, delete, presign |
| `aws.smithy.kotlin:http-client-engine-okhttp` | 1.0.0 | HTTP client engine for AWS SDK |

**Why AWS SDK for B2?** Backblaze B2 implements the S3 API. The AWS SDK is used with a custom endpoint (`https://s3.us-west-004.backblazeb2.com`) and `StaticCredentialsProvider`.

**Files:** `gradle/libs.versions.toml:10-11`, `app/build.gradle.kts:76-77`, `b2/S3ClientFactory.kt:9-19`

## Image Loading

| Library | Version | Purpose |
|---------|---------|---------|
| `io.coil-kt:coil` | 2.7.0 | Primary image loading for thumbnails and detail view |
| `com.github.bumptech.glide:glide` | 4.16.0 | Declared but Coil is primary |

**Coil customization:** Custom `Fetcher.Factory` implementations for B2 thumbnails (`B2ThumbnailFetcher`) and video frames (`VideoFrameFetcher`).

**Files:** `gradle/libs.versions.toml:12-13`, `app/build.gradle.kts:79-80`, `thumbnail/B2ThumbnailFetcher.kt`, `thumbnail/VideoFrameFetcher.kt`

## Security

| Library | Version | Purpose |
|---------|---------|---------|
| `androidx.security:security-crypto` | 1.1.0-alpha06 | EncryptedSharedPreferences for credential storage |

**File:** `gradle/libs.versions.toml:14`, `app/build.gradle.kts:82`, `data/PrefsStore.kt:10-18`

## Async & Background Work

| Library | Version | Purpose |
|---------|---------|---------|
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.8.1 | Kotlin coroutines for all async work |
| `androidx.work:work-runtime-ktx` | 2.9.0 | WorkManager for periodic background tasks |

**Files:** `gradle/libs.versions.toml:15-16`, `app/build.gradle.kts:84-85`

## Video

| Library | Version | Purpose |
|---------|---------|---------|
| `androidx.media3:media3-common` | 1.4.1 | Media3 base types |
| `androidx.media3:media3-transformer` | 1.4.1 | Video transcoding with `Transformer` |
| `androidx.media3:media3-effect` | 1.4.1 | `Presentation` effect for resolution scaling |

**Usage:** `Transcoder.kt` uses `Transformer.Builder` with `EditedMediaItem` and `Presentation.createForHeight()` to transcode videos to 720p or 1080p.

**Files:** `gradle/libs.versions.toml:17`, `app/build.gradle.kts:87-89`, `media/Transcoder.kt:32-165`

## Firebase

| Library | Version | Purpose |
|---------|---------|---------|
| `com.google.firebase:firebase-bom` | 33.13.0 | BOM for Firebase versions |
| `com.google.firebase:firebase-crashlytics-ktx` | (via BOM) | Crash reporting and analytics |

**Files:** `gradle/libs.versions.toml:20`, `app/build.gradle.kts:91-93`, `PhotoBackupApp.kt:60-61`

## Build Plugins

| Plugin | Version | Purpose |
|--------|---------|---------|
| `com.android.application` | AGP 9.1.1 | Android app build |
| `com.google.gms.google-services` | 4.4.2 | Firebase integration |
| `com.google.firebase.crashlytics` | 3.0.3 | Crashlytics symbol upload |

**Files:** `build.gradle.kts:1-5`, `app/build.gradle.kts:1-5`

## Testing

| Library | Version | Purpose |
|---------|---------|---------|
| `junit:junit` | 4.13.2 | Unit testing (declared, no test files exist) |
| `androidx.test.ext:junit` | 1.2.1 | AndroidX test extensions |

**Note:** The project currently has no unit tests or instrumentation tests.

**Files:** `gradle/libs.versions.toml:18-19`, `app/build.gradle.kts:94-95`
