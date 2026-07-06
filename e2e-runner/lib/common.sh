#!/usr/bin/env bash
set -euo pipefail

export MAIN_PACKAGE="com.hriyaan.photostorage"
export COMPANION_PACKAGE="com.photostorage.tester"

if [[ -z "${DEVICE_ID:-}" ]]; then
    export DEVICE_ID
    DEVICE_ID=$(adb get-serialno 2>/dev/null || true)
fi

if [[ -z "${RUN_ID:-}" ]]; then
    if command -v uuidgen >/dev/null 2>&1; then
        export RUN_ID
        RUN_ID=$(uuidgen | cut -d'-' -f1 | tr '[:upper:]' '[:lower:]')
    else
        export RUN_ID
        RUN_ID=$(python3 -c 'import uuid; print(uuid.uuid4().hex[:8])')
    fi
fi

export REPORT_DIR="./e2e-reports"
export ARTIFACT_DIR="./e2e-artifacts/${RUN_ID}"
export B2_UPLOAD_BUCKET="${B2_UPLOAD_BUCKET:-test0307}"
export B2_REF_BUCKET="${B2_REF_BUCKET:-refImages0307}"
export B2_REF_PREFIX="${B2_REF_PREFIX-smoke/}"
export MAESTRO_BIN="${HOME}/.maestro/bin/maestro"
export MAESTRO_JAVA_HOME="${HOME}/.jdks/jdk-17.0.19+10/Contents/Home"

COMPANION_REPORT_DEVICE_PATH="/sdcard/Android/data/${COMPANION_PACKAGE}/files/reports"
MAIN_DB_DEVICE_PATH="/data/data/${MAIN_PACKAGE}/databases/uploads.db"
SCREEN_TIMEOUT_ORIGINAL=$(adb_cmd shell settings get system screen_off_timeout 2>/dev/null || echo "30000")

log() {
    printf '[%s] %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$*"
}

keep_screen_on() {
    log "Keeping screen on during scenario"
    adb_cmd shell settings put system screen_off_timeout 1800000 >/dev/null 2>&1 || true
    adb_cmd shell svc power stayon true >/dev/null 2>&1 || true
}

restore_screen_timeout() {
    log "Restoring screen timeout"
    adb_cmd shell settings put system screen_off_timeout "${SCREEN_TIMEOUT_ORIGINAL}" >/dev/null 2>&1 || true
    adb_cmd shell svc power stayon false >/dev/null 2>&1 || true
}

adb_cmd() {
    if [[ -n "${ANDROID_SERIAL:-}" ]]; then
        adb -s "${ANDROID_SERIAL}" "$@"
    else
        adb "$@"
    fi
}

require_device() {
    if [[ -z "${DEVICE_ID}" ]]; then
        log "ERROR: no Android device detected"
        exit 1
    fi
    log "DEVICE_ID=${DEVICE_ID}"
}

wait_for_logcat() {
    local tag="$1"
    local pattern="$2"
    local timeout="${3:-60}"
    local elapsed=0

    log "Waiting for logcat tag=${tag} pattern=${pattern} timeout=${timeout}s"
    while [[ ${elapsed} -lt ${timeout} ]]; do
        if adb_cmd logcat -d -s "${tag}:I" 2>/dev/null | grep -Eq "${pattern}"; then
            log "Found logcat match"
            return 0
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done

    log "ERROR: timeout waiting for logcat tag=${tag} pattern=${pattern}"
    return 1
}

wait_for_report() {
    local tag="$1"
    local timeout="${2:-60}"
    local device_path="${COMPANION_REPORT_DEVICE_PATH}/${tag}.json"
    local elapsed=0

    log "Waiting for companion report ${device_path}"
    while [[ ${elapsed} -lt ${timeout} ]]; do
        if adb_cmd shell "test -f ${device_path}" 2>/dev/null; then
            log "Companion report ready"
            return 0
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done

    log "ERROR: timeout waiting for companion report"
    return 1
}

wait_for_upload() {
    local tag="$1"
    local timeout="${2:-240}"
    local elapsed=0
    local tmp_db="/tmp/e2e-uploads-${RUN_ID}.db"

    log "Waiting for uploads of ps_test_${tag}_* via DB polling (timeout=${timeout}s)"
    while [[ ${elapsed} -le ${timeout} ]]; do
        local rows=""
        if adb_cmd shell "run-as ${MAIN_PACKAGE} cat ${MAIN_DB_DEVICE_PATH}" >"${tmp_db}" 2>/dev/null; then
            rows=$(sqlite3 "${tmp_db}" "SELECT filename,status FROM uploads WHERE filename LIKE 'ps_test_${tag}_%';" 2>/dev/null || true)
        fi

        if [[ -n "${rows}" ]]; then
            local total
            total=$(echo "${rows}" | wc -l | tr -d ' ')
            local uploaded
            uploaded=$(echo "${rows}" | grep -cE '\|uploaded$' || true)
            log "  ${uploaded}/${total} matching uploads completed (${elapsed}s elapsed)"

            local pending
            pending=$(echo "${rows}" | grep -vE '\|uploaded$' || true)
            if [[ -z "${pending}" ]]; then
                rm -f "${tmp_db}"
                log "All matching uploads completed"
                return 0
            fi

            local permanent_fail
            permanent_fail=$(echo "${rows}" | grep '\|permanently_failed$' || true)
            if [[ -n "${permanent_fail}" ]]; then
                rm -f "${tmp_db}"
                log "ERROR: permanent upload failure detected"
                return 1
            fi
        fi

        sleep 2
        elapsed=$((elapsed + 2))
    done

    rm -f "${tmp_db}"
    log "ERROR: timeout waiting for uploads"
    return 1
}

assert_no_upload() {
    local tag="$1"
    local timeout="${2:-20}"
    local elapsed=0
    local tmp_db="/tmp/e2e-uploads-${RUN_ID}.db"

    log "Asserting no uploads occur while offline"
    while [[ ${elapsed} -lt ${timeout} ]]; do
        local rows=""
        if adb_cmd shell "run-as ${MAIN_PACKAGE} cat ${MAIN_DB_DEVICE_PATH}" >"${tmp_db}" 2>/dev/null; then
            rows=$(sqlite3 "${tmp_db}" "SELECT filename,status FROM uploads WHERE filename LIKE 'ps_test_${tag}_%';" 2>/dev/null || true)
        fi

        if [[ -n "${rows}" ]]; then
            local uploaded
            uploaded=$(echo "${rows}" | grep -E '\|uploaded$' || true)
            if [[ -n "${uploaded}" ]]; then
                rm -f "${tmp_db}"
                log "ERROR: upload happened while offline"
                return 1
            fi
        fi

        sleep 2
        elapsed=$((elapsed + 2))
    done

    rm -f "${tmp_db}"
    log "No uploads occurred while offline"
    return 0
}

pull_db() {
    local run_id="$1"
    local dest="${ARTIFACT_DIR}/upload-${run_id}.db"

    log "Pulling SQLite DB to ${dest}"
    mkdir -p "${ARTIFACT_DIR}"
    adb_cmd shell "run-as ${MAIN_PACKAGE} cat ${MAIN_DB_DEVICE_PATH}" > "${dest}" 2>/dev/null || {
        log "WARNING: failed to pull DB"
        return 1
    }
}

pull_report() {
    local tag="$1"
    local device_path="${COMPANION_REPORT_DEVICE_PATH}/${tag}.json"
    local dest="${REPORT_DIR}/${tag}.json"

    log "Pulling companion report to ${dest}"
    mkdir -p "${REPORT_DIR}"
    adb_cmd pull "${device_path}" "${dest}" >/dev/null 2>&1 || {
        log "WARNING: failed to pull companion report"
        return 1
    }
}

clear_main_app_data() {
    log "Clearing main app data"
    adb_cmd shell pm clear "${MAIN_PACKAGE}" >/dev/null
}

grant_main_app_permissions() {
    log "Granting main app permissions"
    adb_cmd shell pm grant "${MAIN_PACKAGE}" android.permission.READ_MEDIA_IMAGES || true
    adb_cmd shell pm grant "${MAIN_PACKAGE}" android.permission.READ_MEDIA_VIDEO || true
    adb_cmd shell pm grant "${MAIN_PACKAGE}" android.permission.POST_NOTIFICATIONS || true
}

inject_media() {
    local tag="$1"
    local count="$2"
    local type="$3"
    local prefix="${4-${B2_REF_PREFIX}}"
    local seed="${5:-}"

    log "Injecting ${count} ${type}(s) from ${B2_REF_BUCKET}/${prefix}"

    local extras=()
    extras+=(--es tag "${tag}")
    extras+=(--ei count "${count}")
    extras+=(--es type "${type}")
    extras+=(--es refBucket "${B2_REF_BUCKET}")
    [[ -n "${prefix}" ]] && extras+=(--es prefix "${prefix}")
    [[ -n "${seed}" ]] && extras+=(--ei seed "${seed}")

    ensure_companion_foreground

    adb_cmd shell am start-foreground-service \
        -a com.photostorage.tester.INJECT_PHOTOS \
        "${extras[@]}" \
        -n "${COMPANION_PACKAGE}/.InjectionService" || true

    wait_for_report "${tag}" 120
}

rebuild_report() {
    local tag="$1"
    local device_path="${COMPANION_REPORT_DEVICE_PATH}/${tag}.json"

    log "Rebuilding companion report for tag ${tag}"
    ensure_companion_foreground

    # Remove the stale report so wait_for_report detects the new one.
    adb_cmd shell rm -f "${device_path}" >/dev/null 2>&1 || true

    adb_cmd shell am start-service \
        -a com.photostorage.tester.REPORT_INJECTED \
        --es tag "${tag}" \
        -n "${COMPANION_PACKAGE}/.InjectionService" || true

    wait_for_report "${tag}" 120
}

ensure_companion_foreground() {
    log "Bringing companion app to foreground"
    adb_cmd shell am start -n "${COMPANION_PACKAGE}/.MainActivity" >/dev/null 2>&1 || true
    sleep 1
}

delete_media_by_tag() {
    local tag="$1"

    log "Deleting injected media tagged ${tag}"
    ensure_companion_foreground
    adb_cmd shell am start-service \
        -a com.photostorage.tester.DELETE_BY_TAG \
        --es tag "${tag}" \
        -n "${COMPANION_PACKAGE}/.InjectionService" || true
}

wipe_all_test_media() {
    log "Wiping all test media from device"
    ensure_companion_foreground
    adb_cmd shell am start-service \
        -a com.photostorage.tester.WIPE_ALL_TEST_MEDIA \
        -n "${COMPANION_PACKAGE}/.InjectionService" || true
}

run_maestro() {
    local flow="$1"

    if [[ ! -d "${MAESTRO_JAVA_HOME}" ]]; then
        log "ERROR: Java 17+ not found at ${MAESTRO_JAVA_HOME}"
        exit 1
    fi

    if [[ ! -x "${MAESTRO_BIN}" ]]; then
        log "ERROR: Maestro not found at ${MAESTRO_BIN}"
        exit 1
    fi

    log "Running Maestro flow ${flow}"
    mkdir -p "${ARTIFACT_DIR}/maestro-output"

    local output_file="${ARTIFACT_DIR}/maestro-output/maestro.log"

    JAVA_HOME="${MAESTRO_JAVA_HOME}" PATH="${HOME}/.maestro/bin:${PATH}" \
        "${MAESTRO_BIN}" test "${flow}" >"${output_file}" 2>&1 || {
        log "ERROR: Maestro flow ${flow} failed"
        return 1
    }
}

verify_bucket() {
    local tag="$1"
    shift
    local report_path="${REPORT_DIR}/${tag}.json"

    log "Verifying bucket state for tag ${tag}"
    uv run --with-requirements "./e2e-runner/requirements.txt" \
        ./e2e-runner/verify_bucket.py \
        --tag "${tag}" \
        --report "${report_path}" \
        --bucket "${B2_UPLOAD_BUCKET}" \
        --output "${REPORT_DIR}" \
        "$@"
}

cleanup_bucket() {
    local tag="$1"

    if [[ "${tag}" == "--all-test-media" ]]; then
        log "Cleaning up all test-media bucket objects"
        uv run --with-requirements "./e2e-runner/requirements.txt" \
            ./e2e-runner/cleanup_bucket.py \
            --all-test-media \
            --yes \
            --bucket "${B2_UPLOAD_BUCKET}" || true
    else
        log "Cleaning up bucket objects for tag ${tag}"
        uv run --with-requirements "./e2e-runner/requirements.txt" \
            ./e2e-runner/cleanup_bucket.py \
            --tag "${tag}" \
            --yes \
            --bucket "${B2_UPLOAD_BUCKET}" || true
    fi
}

empty_upload_bucket() {
    log "Emptying upload bucket ${B2_UPLOAD_BUCKET}"
    uv run --with-requirements "./e2e-runner/requirements.txt" \
        ./e2e-runner/cleanup_bucket.py \
        --empty-bucket \
        --yes \
        --bucket "${B2_UPLOAD_BUCKET}" || true
}

delete_remote_index() {
    log "Deleting remote index from bucket ${B2_UPLOAD_BUCKET}"
    uv run --with-requirements "./e2e-runner/requirements.txt" \
        ./e2e-runner/cleanup_bucket.py \
        --delete-key "index/photo-storage-index.sqlite" \
        --yes \
        --bucket "${B2_UPLOAD_BUCKET}" || true
}

pull_remote_index() {
    local run_id="$1"
    local dest="${ARTIFACT_DIR}/remote-index-${run_id}.sqlite"

    log "Pulling remote index to ${dest}"
    mkdir -p "${ARTIFACT_DIR}"
    uv run --with-requirements "./e2e-runner/requirements.txt" \
        ./e2e-runner/verify_index.py \
        --bucket "${B2_UPLOAD_BUCKET}" \
        --download-only \
        --output "${dest}" >/dev/null 2>&1 || {
        log "WARNING: failed to pull remote index"
        return 1
    }
}

verify_db() {
    local db_path="$1"
    shift

    log "Verifying DB state: ${db_path}"
    uv run --with-requirements "./e2e-runner/requirements.txt" \
        ./e2e-runner/verify_db.py \
        --db "${db_path}" \
        "$@"
}

verify_index() {
    local local_db="$1"
    shift

    log "Verifying remote index against local DB: ${local_db}"
    uv run --with-requirements "./e2e-runner/requirements.txt" \
        ./e2e-runner/verify_index.py \
        --bucket "${B2_UPLOAD_BUCKET}" \
        --local-db "${local_db}" \
        "$@"
}

collect_logcat() {
    local run_id="$1"
    local dest="${ARTIFACT_DIR}/logcat-${run_id}.txt"

    log "Collecting logcat"
    adb_cmd logcat -d >"${dest}" 2>/dev/null || true
}

collect_screenshot() {
    local run_id="$1"
    local dest="${ARTIFACT_DIR}/screenshot-${run_id}.png"

    log "Capturing screenshot"
    adb_cmd shell screencap -p >"${dest}" 2>/dev/null || true
}

collect_maestro_artifacts() {
    log "Collecting Maestro artifacts"

    if [[ -d ".maestro" ]]; then
        cp -R ".maestro" "${ARTIFACT_DIR}/maestro-output/" 2>/dev/null || true
    fi

    find . -maxdepth 1 -name '*.png' -type f -exec cp {} "${ARTIFACT_DIR}/" \; 2>/dev/null || true
}

collect_artifacts() {
    log "Collecting artifacts to ${ARTIFACT_DIR}"
    mkdir -p "${ARTIFACT_DIR}"

    collect_logcat "${RUN_ID}"
    collect_screenshot "${RUN_ID}"
    pull_report "${RUN_ID}" || true
    pull_db "${RUN_ID}" || true
    collect_maestro_artifacts
}

zip_artifacts() {
    local zip_path="./e2e-artifacts/${RUN_ID}.zip"

    if [[ -d "${ARTIFACT_DIR}" ]]; then
        log "Zipping artifacts to ${zip_path}"
        (cd "./e2e-artifacts" && zip -rq "${RUN_ID}.zip" "${RUN_ID}") 2>/dev/null || true
    fi
}
