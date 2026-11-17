#!/usr/bin/env bash
# Launches the packaged app against a throwaway data folder and checks that it starts cleanly:
# runtime modules, native libraries, migrations and the menu bar item. Exits non-zero on failure.
set -euo pipefail
cd "$(dirname "$0")/../.."

APP="${1:-target/package/image/Schedule Tracker.app}"
WAIT_SECONDS="${WAIT_SECONDS:-15}"
SANDBOX="$(mktemp -d)"
trap 'kill "${PID:-0}" 2>/dev/null || true; rm -rf "${SANDBOX}"' EXIT

JAVA_TOOL_OPTIONS="-Dscheduletracker.dataDir=${SANDBOX}/data -Dscheduletracker.logDir=${SANDBOX}/logs" \
    "${APP}/Contents/MacOS/Schedule Tracker" > "${SANDBOX}/stdout.log" 2>&1 &
PID=$!
sleep "${WAIT_SECONDS}"

LOG="${SANDBOX}/logs/schedule-tracker.log"
fail() { echo "FAIL: $1" >&2; cat "${SANDBOX}/stdout.log" >&2; [ -f "${LOG}" ] && cat "${LOG}" >&2; exit 1; }

kill -0 "${PID}" 2>/dev/null || fail "the app exited during startup"
[ -f "${LOG}" ] || fail "no log file was written"
grep -q "Packaged app: /" "${LOG}" || fail "not running from the bundle"
grep -q "Database schema at version" "${LOG}" || fail "migrations did not run"
grep -q " ERROR " "${LOG}" && fail "errors were logged"
grep -qi "unavailable" "${LOG}" && fail "a native integration is unavailable"
[ -f "${SANDBOX}/data/schedule.db" ] || fail "no database was created"
ls "${SANDBOX}"/data/backups/schedule-*-auto.db >/dev/null 2>&1 || fail "the startup backup was not made"
grep -rqs "\.openjfx\|sqlite-.*-libsqlitejdbc" "${SANDBOX}/stdout.log" && fail "native libraries were extracted at run time"

echo "OK: the app started cleanly from ${APP}"
grep -E "starting|Packaged app|Database schema" "${LOG}"
