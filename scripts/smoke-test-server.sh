#!/usr/bin/env bash
# Smoke-tests an installed Resona Server: starts the given launcher with a throwaway data folder,
# then checks that the health check, web player, dashboard and sign-in all work.
#
#   scripts/smoke-test-server.sh /opt/resona-server/bin/resona-server
#   scripts/smoke-test-server.sh "/c/Program Files/resona-server/resona-server.exe"   # Git Bash
#
# Used by the release workflow on Linux, macOS and Windows; also handy on a test machine.
set -euo pipefail

launcher="${1:?usage: smoke-test-server.sh <path to resona-server launcher>}"
port="${RESONA_SMOKE_PORT:-18169}"
data_dir="$(mktemp -d)"
media_dir="$(mktemp -d)"
user="smoke-admin"
# Random per run; never a real credential.
pass="smoke-$(date +%s)-$RANDOM-$RANDOM"
base="http://127.0.0.1:${port}"
log="${data_dir}/server.log"

cleanup() {
  if [ -n "${pid:-}" ]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi
  # Windows launchers can leave the JVM running after the wrapper exits.
  if command -v taskkill >/dev/null 2>&1; then taskkill //F //IM resona-server.exe >/dev/null 2>&1 || true; fi
  rm -rf "$data_dir" "$media_dir"
}
trap cleanup EXIT

fail() {
  echo "SMOKE TEST FAILED: $*" >&2
  echo "--- server log ---" >&2
  # The log holds no secrets: the admin password is passed in, so it is never printed.
  cat "$log" >&2 2>/dev/null || true
  exit 1
}

# A native Windows launcher needs Windows paths, not Git Bash ones.
data_arg="$data_dir"; media_arg="$media_dir"
if command -v cygpath >/dev/null 2>&1; then data_arg="$(cygpath -w "$data_dir")"; media_arg="$(cygpath -w "$media_dir")"; fi

echo "Starting $launcher on port $port"
RESONA_ADMIN_USER="$user" RESONA_ADMIN_PASSWORD="$pass" \
  "$launcher" --host 127.0.0.1 --port "$port" --data-dir "$data_arg" --scan-root "$media_arg" \
  >"$log" 2>&1 &
pid=$!

for _ in $(seq 1 60); do
  if curl -fsS "$base/health" >/dev/null 2>&1; then break; fi
  kill -0 "$pid" 2>/dev/null || fail "the server exited during start-up"
  sleep 1
done
curl -fsS "$base/health" | grep -q '"status":"ok"' || fail "/health did not answer within 60 seconds"
echo "ok  /health"

curl -fsS "$base/" | grep -qi '<html' || fail "the web player (/) did not load"
echo "ok  web player"
curl -fsS "$base/dashboard" | grep -qi '<html' || fail "the dashboard did not load"
echo "ok  dashboard"

login=$(curl -sS -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' \
  -d "{\"username\":\"$user\",\"password\":\"$pass\"}" "$base/api/auth/login")
[ "$login" = "200" ] || fail "signing in returned HTTP $login"
echo "ok  sign-in"

bad=$(curl -sS -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' \
  -d "{\"username\":\"$user\",\"password\":\"wrong-password\"}" "$base/api/auth/login")
[ "$bad" = "401" ] || fail "a wrong password returned HTTP $bad instead of 401"
echo "ok  wrong password refused"

echo "Smoke test passed."
