#!/usr/bin/env bash
set -euo pipefail

# Scenario: delete injected media from the device, trigger an index sync, and
# confirm the cloud copies remain intact.
#
# Assumptions:
# - The main app has no SYNC_NOW broadcast receiver, so index sync is triggered
#   via Maestro by tapping the Gallery overflow-menu "Back up index now" item.
# - IndexSyncWorker logs to logcat with the tag "IndexSyncWorker" and the
#   completion marker "Index uploaded".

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

# 3. Inject photos
log "Injecting photos from ${B2_REF_BUCKET}/${B2_REF_PREFIX}"
inject_media "${RUN_ID}" 3 "photo" "${B2_REF_PREFIX}" 42

# 4. Log in and wait for uploads
log "Driving UI with Maestro"
run_maestro maestroTests/wait-for-gallery.yaml

log "Waiting for uploads to complete"
wait_for_upload "${RUN_ID}"

# 5. Verify the initial upload
log "Verifying initial bucket state"
pull_report "${RUN_ID}"
verify_bucket "${RUN_ID}"

# 6. Delete injected media from the device
log "Deleting injected media from device"
delete_media_by_tag "${RUN_ID}"

# 7. Trigger an index sync in the main app
log "Triggering index sync via Maestro"
run_maestro maestroTests/trigger-index-sync.yaml

# 8. Wait for the index sync to finish
log "Waiting for IndexSyncWorker completion"
wait_for_logcat "IndexSyncWorker" "Index uploaded" 60

# 9. Verify upload-bucket objects still exist
log "Verifying cloud objects still exist after device deletion"
verify_bucket "${RUN_ID}"

log "Scenario passed"
