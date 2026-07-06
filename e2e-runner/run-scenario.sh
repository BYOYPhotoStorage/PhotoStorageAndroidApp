#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
    echo "Usage: $0 <scenario-file>"
    exit 1
fi

SCENARIO_FILE="$1"
if [[ ! -f "${SCENARIO_FILE}" ]]; then
    echo "ERROR: scenario file not found: ${SCENARIO_FILE}"
    exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=lib/common.sh
source "${SCRIPT_DIR}/lib/common.sh"

require_device

mkdir -p "${REPORT_DIR}"
mkdir -p "${ARTIFACT_DIR}"

keep_screen_on

cleanup() {
    local exit_code=$?
    log "Cleaning up"

    collect_artifacts || true
    zip_artifacts || true
    if declare -f scenario_cleanup >/dev/null; then
        scenario_cleanup || true
    else
        cleanup_bucket "${RUN_ID}" || true
        delete_media_by_tag "${RUN_ID}" || true
    fi
    adb_cmd shell cmd connectivity airplane-mode disable >/dev/null 2>&1 || true
    restore_screen_timeout || true

    if [[ ${exit_code} -ne 0 ]]; then
        log "FAILED — artifacts in ${ARTIFACT_DIR}"
        log "               zipped at ./e2e-artifacts/${RUN_ID}.zip"
    fi
}
trap cleanup EXIT

log "Starting scenario: ${SCENARIO_FILE}"
log "RUN_ID=${RUN_ID}"

# shellcheck source=/dev/null
source "${SCENARIO_FILE}"

log "Scenario passed"
