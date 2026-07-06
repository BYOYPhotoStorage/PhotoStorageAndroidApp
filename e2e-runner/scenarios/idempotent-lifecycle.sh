#!/usr/bin/env bash
set -euo pipefail

# Scenario: idempotent photo lifecycle (checkpointed).
#
# This version pauses after every major step, prints what happened and what is
# expected, and waits for the human operator to press Enter before continuing.
#
# 1. Empty the test bucket.
# 2. Clear the app and wipe test media.
# 3. Inject "existing" photos/videos before launch.
# 4. Log in, enable auto-upload and videos, and wait for existing media to upload.
# 5. Back up the SQLite index and verify it matches the local DB.
# 6. Inject "new" photos/videos while the app is running and wait for upload.
# 7. Delete the new items locally only and verify cloud copies remain.
# 8. Delete the new items from the cloud and verify B2 objects are removed.
# 9. Re-sync the index and verify the remote index matches the final local DB.

source "$(dirname "${BASH_SOURCE[0]}")/../lib/common.sh"

EXISTING_TAG="lifecycle-existing-${RUN_ID}"
NEW_TAG="lifecycle-new-${RUN_ID}"

log "RUN_ID=${RUN_ID}"
log "EXISTING_TAG=${EXISTING_TAG}"
log "NEW_TAG=${NEW_TAG}"

checkpoint() {
    local step="$1"
    local description="$2"
    local expectations="$3"

    log ""
    log "============================================"
    log "CHECKPOINT ${step}"
    log "--------------------------------------------"
    log "What happened: ${description}"
    log "Expected:       ${expectations}"
    log "============================================"
    log "Press Enter to continue..."
    read -r _
}

scenario_cleanup() {
    log "Scenario cleanup: removing all test media and remote index"
    cleanup_bucket --all-test-media
    delete_remote_index
    wipe_all_test_media
}

# 1. Empty the test bucket.
log "Step 1/10: Emptying upload bucket"
empty_upload_bucket
checkpoint "1/10" \
    "Upload bucket ${B2_UPLOAD_BUCKET} emptied of objects under photos/, videos/, thumbnails/, and index/." \
    "Bucket contains no media or index objects from previous runs."

# 2. Clean the device and app.
log "Step 2/10: Clearing main app data and wiping previous test media"
clear_main_app_data
wipe_all_test_media
checkpoint "2/10" \
    "Main app data cleared and all ps_test_* media removed from MediaStore." \
    "App has no uploads.db or preferences; device has no test photos/videos."

# 3. Install / ensure APKs are present.
log "Step 3/10: Installing main and companion APKs"
if [[ "${SKIP_INSTALL:-false}" != "true" ]]; then
    ./gradlew :app:installDebug :companion:installDebug --console=plain --quiet
else
    log "SKIP_INSTALL=true; skipping APK install"
fi
grant_main_app_permissions
checkpoint "3/10" \
    "Main and companion APKs installed and permissions granted." \
    "Both apps are on the device with media/notification permissions."

# 4. Inject "existing" media before launch.
log "Step 4/10: Injecting existing media before launch"
inject_media "${EXISTING_TAG}" 2 "photo" "${B2_REF_PREFIX}" 1001
inject_media "${EXISTING_TAG}" 1 "video" "${B2_REF_PREFIX}" 1002
rebuild_report "${EXISTING_TAG}"
checkpoint "4/10" \
    "Injected 2 existing photos and 1 existing video; companion report rebuilt." \
    "Device MediaStore contains 3 items with names matching ps_test_${EXISTING_TAG}_%."

# 5. Launch the app and backfill existing media.
log "Step 5/10: Logging in and waiting for existing media uploads"
run_maestro maestroTests/idempotent-lifecycle-onboard.yaml
wait_for_upload "${EXISTING_TAG}"
checkpoint "5/10" \
    "App logged in with auto-upload and videos enabled; existing media uploaded." \
    "Local DB shows 3 rows for ${EXISTING_TAG} with status=uploaded and localPresent=1."

# 6. Back up the SQLite index.
log "Step 6/10: Backing up SQLite index"
run_maestro maestroTests/idempotent-lifecycle-backup-index.yaml
wait_for_logcat "IndexSyncWorker" "Index uploaded" 60
pull_db "${RUN_ID}-baseline"
verify_index \
    "${ARTIFACT_DIR}/upload-${RUN_ID}-baseline.db" \
    --tag "${EXISTING_TAG}"
checkpoint "6/10" \
    "Index uploaded to s3://${B2_UPLOAD_BUCKET}/index/photo-storage-index.sqlite and verified." \
    "Remote index contains the same 3 existing rows as the local baseline DB."

# 7. Inject "new" media after launch.
log "Step 7/10: Injecting new media while app is running"
inject_media "${NEW_TAG}" 2 "photo" "${B2_REF_PREFIX}" 2001
inject_media "${NEW_TAG}" 1 "video" "${B2_REF_PREFIX}" 2002
rebuild_report "${NEW_TAG}"
wait_for_upload "${NEW_TAG}"
checkpoint "7/10" \
    "Injected 2 new photos and 1 new video while app ran; new media uploaded." \
    "Local DB now has 6 uploaded rows total (3 existing + 3 new)."

log "Verifying both existing and new media are in the bucket"
pull_report "${EXISTING_TAG}"
pull_report "${NEW_TAG}"
verify_bucket "${EXISTING_TAG}"
verify_bucket "${NEW_TAG}"
checkpoint "7b/10" \
    "Bucket verification passed for both existing and new media." \
    "B2 contains photo/video objects and thumbnails for both tags."

# 8. Delete new media locally only.
log "Step 8/10: Deleting new media locally only"
run_maestro maestroTests/idempotent-lifecycle-delete-local.yaml
log "Waiting for local delete to settle"
sleep 5
pull_db "${RUN_ID}-after-local-delete"
verify_bucket "${NEW_TAG}"
verify_db \
    "${ARTIFACT_DIR}/upload-${RUN_ID}-after-local-delete.db" \
    --tag "${NEW_TAG}" \
    --expect-count 3 \
    --expect-local-present false \
    --expect-status uploaded
checkpoint "8/10" \
    "New media deleted from device only; cloud copies remain." \
    "B2 still has new-media objects; DB shows new rows with localPresent=0, status=uploaded."

# 9. Delete new media from the cloud.
log "Step 9/10: Deleting new media from the cloud"
run_maestro maestroTests/idempotent-lifecycle-delete-cloud.yaml
log "Waiting for cloud delete to settle"
sleep 5
pull_db "${RUN_ID}-after-cloud-delete"
verify_bucket "${NEW_TAG}" --expect-found false
verify_bucket "${EXISTING_TAG}"
verify_db \
    "${ARTIFACT_DIR}/upload-${RUN_ID}-after-cloud-delete.db" \
    --tag "${NEW_TAG}" \
    --expect-count 3 \
    --expect-local-present false \
    --expect-status cloud_deleted \
    --expect-cloud-deleted
checkpoint "9/10" \
    "New media deleted from B2; existing media untouched." \
    "No new-media objects remain in bucket; existing objects remain; DB shows new rows as cloud_deleted."

# 10. Re-sync the SQLite index.
log "Step 10/10: Re-syncing SQLite index and verifying final state"
run_maestro maestroTests/idempotent-lifecycle-backup-index.yaml
wait_for_logcat "IndexSyncWorker" "Index uploaded" 60
pull_db "${RUN_ID}-final"
verify_index \
    "${ARTIFACT_DIR}/upload-${RUN_ID}-final.db" \
    --tag "${EXISTING_TAG}" \
    --tag "${NEW_TAG}"
checkpoint "10/10" \
    "Final index backed up and matches the local DB, including cloud_deleted records." \
    "Remote index contains 3 uploaded existing rows and 3 cloud_deleted new rows."

log "Scenario passed"
