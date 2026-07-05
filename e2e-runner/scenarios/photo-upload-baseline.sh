#!/usr/bin/env bash
set -euo pipefail

# Scenario: inject photos, log in, and verify they upload to the test bucket.
#
# Assumptions:
# - Reference media exists in s3://refImages0307/smoke/.
# - The companion app is installed as com.photostorage.tester.
# - Maestro flow maestroTests/wait-for-gallery.yaml logs in with the test0307
#   shortcut and stops at the gallery (it does NOT sign out, because signing out
#   stops the upload pipeline).
# - Upload completion is detected by polling the main app's SQLite DB; the
#   UploadWorker writes to the in-app FileLogger, not logcat.

source "$(dirname "${BASH_SOURCE[0]}")/../lib/common.sh"

log "RUN_ID=${RUN_ID}"

# 1. Reset state
log "Clearing main app data and wiping previous test media"
clear_main_app_data
wipe_all_test_media

# 2. Install / ensure APKs are present
if [[ "${SKIP_INSTALL:-false}" != "true" ]]; then
    log "Installing main and companion APKs"
    ./gradlew :app:installDebug :companion:installDebug --console=plain --quiet
else
    log "SKIP_INSTALL=true; skipping APK install"
fi

# 3. Grant permissions after install / clear
grant_main_app_permissions

# 4. Inject photos from the reference bucket
log "Injecting photos from ${B2_REF_BUCKET}/${B2_REF_PREFIX}"
inject_media "${RUN_ID}" 3 "photo" "${B2_REF_PREFIX}" 42

# 5. Run Maestro onboarding and wait for gallery
log "Driving UI with Maestro"
run_maestro maestroTests/wait-for-gallery.yaml

# 6. Wait for the upload worker to finish
log "Waiting for uploads to complete"
wait_for_upload "${RUN_ID}"

# 7. Pull the companion report and verify the upload bucket
log "Verifying bucket state"
pull_report "${RUN_ID}"
verify_bucket "${RUN_ID}"

# 8. Pull DB for post-hoc inspection
log "Pulling SQLite DB"
pull_db "${RUN_ID}"

log "Scenario passed"
