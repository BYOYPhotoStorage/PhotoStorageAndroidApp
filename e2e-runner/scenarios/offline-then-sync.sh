#!/usr/bin/env bash
set -euo pipefail

# Scenario: capture media while the device is online, go offline before uploads
# finish, and confirm uploads resume when connectivity returns.
#
# Assumptions:
# - The companion app needs network to list the reference bucket, so injection
#   and login happen while online. Airplane mode is enabled immediately after
#   login to test that the upload pipeline pauses while offline.
# - Upload completion is detected by polling the main app's SQLite DB.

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

grant_main_app_permissions

# 3. Inject photos and videos while online
log "Injecting media from ${B2_REF_BUCKET}/${B2_REF_PREFIX}"
inject_media "${RUN_ID}" 3 "both" "${B2_REF_PREFIX}" 42

# 4. Log in while online
log "Driving UI with Maestro"
run_maestro maestroTests/wait-for-gallery.yaml

# 5. Go offline
log "Enabling airplane mode"
adb_cmd shell cmd connectivity airplane-mode enable

# 6. Assert no upload completes while offline
log "Asserting no uploads complete while offline"
assert_no_upload "${RUN_ID}" 20

# 7. Come back online and wait for uploads
log "Disabling airplane mode"
adb_cmd shell cmd connectivity airplane-mode disable

log "Waiting for uploads to complete"
wait_for_upload "${RUN_ID}"

# 8. Verify bucket state
log "Verifying bucket state"
pull_report "${RUN_ID}"
verify_bucket "${RUN_ID}"

log "Scenario passed"
