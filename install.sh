#!/usr/bin/env bash
# Resona Server installer — Jellyfin-style, idempotent, systemd-based.
#
#   ./install.sh                       # build from this checkout and install
#   ./install.sh --dist-dir DIR        # install a prebuilt installDist/ directory
#   ./install.sh --uninstall           # remove the service and binaries (data is kept)
#
# It creates the 'resona' system user, /opt/resona, /var/lib/resona,
# /etc/resona/resona.env and /srv/music, installs a systemd unit, and optionally
# installs ffmpeg, aria2 + yt-dlp for link imports. Re-running upgrades in place.
set -euo pipefail

PROGRAM=${0##*/}
SCRIPT_DIR=$(cd "$(dirname "$0")" && pwd)
REPO_ROOT="$SCRIPT_DIR"

SERVICE=resona-server
INSTALL_DIR=${RESONA_INSTALL_DIR:-/opt/resona}
DATA_DIR=${RESONA_DATA_DIR:-/var/lib/resona}
CONFIG_DIR=${RESONA_CONFIG_DIR:-/etc/resona}
MEDIA_DIR=${RESONA_MEDIA_DIR:-/srv/music}
HOST=${RESONA_HOST:-127.0.0.1}
PORT=${RESONA_PORT:-8169}
SERVICE_USER=${RESONA_SERVICE_USER:-resona}
ADMIN_USER=${RESONA_ADMIN_USER:-admin}
DIST_DIR=${RESONA_DIST_DIR:-}

HOST_SET=0
PORT_SET=0
DATA_SET=0
MEDIA_SET=0
USER_SET=0
NO_SERVICE=0
INSTALL_DEPS=1
LINK_IMPORT=0
DRY_RUN=0
UNINSTALL=0
PURGE_DATA=0

log()  { printf '[resona] %s\n' "$*"; }
warn() { printf '[resona] WARNING: %s\n' "$*" >&2; }
die()  { printf '[resona] ERROR: %s\n' "$*" >&2; exit 1; }

usage() {
  cat <<EOF
Usage: $PROGRAM [options]

  --dist-dir DIR        Install a prebuilt 'installDist' directory instead of building.
  --prefix DIR          Binary directory (default: $INSTALL_DIR)
  --data-dir DIR        Database + uploads (default: $DATA_DIR)
  --config-dir DIR      Environment file directory (default: $CONFIG_DIR)
  --media-dir DIR       Library scan root (default: $MEDIA_DIR)
  --host HOST           Bind address (default: $HOST; loopback is safest)
  --port PORT           HTTP port (default: $PORT)
  --user NAME           Service user (default: $SERVICE_USER)
  --admin-user NAME     First admin account (default: $ADMIN_USER)
  --with-link-import    Also turn on importing media from links (admins can do it in the dashboard)
                        (off by default: only import media you have the right to keep).
  --no-deps             Do not install ffmpeg / aria2 / yt-dlp.
  --no-service          Do not install/start the systemd unit.
  --dry-run             Print actions without changing the system (needs --dist-dir).
  --uninstall           Stop and remove the service + binaries (keeps data/config).
  --purge-data          With --uninstall, also delete data and config directories.
  -h, --help            Show this help.

First account: leave the password empty (or run without a terminal) and create the admin
account in your browser on first visit. Or set RESONA_ADMIN_PASSWORD / enter it at the prompt.
Forgot a username or password later? Run: sudo resona-reset-password
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --dist-dir)    [ $# -ge 2 ] || die "--dist-dir needs a value"; DIST_DIR=$2; shift 2 ;;
    --prefix)      [ $# -ge 2 ] || die "--prefix needs a value"; INSTALL_DIR=$2; shift 2 ;;
    --data-dir)    [ $# -ge 2 ] || die "--data-dir needs a value"; DATA_DIR=$2; DATA_SET=1; shift 2 ;;
    --config-dir)  [ $# -ge 2 ] || die "--config-dir needs a value"; CONFIG_DIR=$2; shift 2 ;;
    --media-dir)   [ $# -ge 2 ] || die "--media-dir needs a value"; MEDIA_DIR=$2; MEDIA_SET=1; shift 2 ;;
    --host)        [ $# -ge 2 ] || die "--host needs a value"; HOST=$2; HOST_SET=1; shift 2 ;;
    --port)        [ $# -ge 2 ] || die "--port needs a value"; PORT=$2; PORT_SET=1; shift 2 ;;
    --user)        [ $# -ge 2 ] || die "--user needs a value"; SERVICE_USER=$2; shift 2 ;;
    --admin-user)  [ $# -ge 2 ] || die "--admin-user needs a value"; ADMIN_USER=$2; USER_SET=1; shift 2 ;;
    --no-deps)     INSTALL_DEPS=0; shift ;;
    --with-link-import) INSTALL_DEPS=1; LINK_IMPORT=1; shift ;;
    --no-service)  NO_SERVICE=1; shift ;;
    --dry-run)     DRY_RUN=1; shift ;;
    --uninstall)   UNINSTALL=1; shift ;;
    --purge-data)  PURGE_DATA=1; shift ;;
    -h|--help)     usage; exit 0 ;;
    *)             die "unknown option: $1 (try --help)" ;;
  esac
done

ENV_FILE="$CONFIG_DIR/resona.env"
UNIT_PATH="/etc/systemd/system/$SERVICE.service"
UNIT_SOURCE="$REPO_ROOT/deploy/resona-server.service"

as_root() {
  if [ "$DRY_RUN" -eq 1 ]; then
    printf '  [dry-run]'
    printf ' %q' "$@"
    printf '\n'
    return 0
  fi
  if [ "$(id -u)" -eq 0 ]; then
    "$@"
  else
    sudo "$@"
  fi
}

env_value() {
  key=$1
  fallback=$2
  if [ -f "$ENV_FILE" ]; then
    line=$(grep -m 1 "^${key}=" "$ENV_FILE" 2>/dev/null || true)
    if [ -n "$line" ]; then
      printf '%s' "${line#*=}"
      return 0
    fi
  fi
  printf '%s' "$fallback"
}

ensure_env_key() {
  key=$1
  value=$2
  tmp=$(mktemp)
  if [ -f "$ENV_FILE" ]; then
    awk -v k="$key" '$0 !~ ("^" k "=")' "$ENV_FILE" > "$tmp"
  fi
  printf '%s=%s\n' "$key" "$value" >> "$tmp"
  as_root install -m 0600 -o root -g root "$tmp" "$ENV_FILE"
  rm -f "$tmp"
}

guard_dir() {
  case "$1" in
    ""|"/"|"/etc"|"/usr"|"/var"|"/opt"|"/home")
      die "refusing to operate on a critical directory: $1" ;;
  esac
}


detect_systemd() {
  if [ "$(uname -s)" != "Linux" ] || ! command -v systemctl >/dev/null 2>&1; then
    SYSTEMD=0
  else
    SYSTEMD=1
  fi
}

check_java() {
  if ! command -v java >/dev/null 2>&1; then
    die "Java 17+ is required (JDK to build from source, JRE to run a prebuilt distribution)."
  fi
  major=$(java -version 2>&1 | awk -F'"' '/version/ {print $2}' | awk -F. '{print ($1 == "1" ? $2 : $1)}')
  case "$major" in
    ''|*[!0-9]*) warn "could not parse Java version; continuing" ;;
    *) [ "$major" -ge 17 ] 2>/dev/null || die "Java 17+ required (found $major)." ;;
  esac
}

install_yt_dlp() {
  tmp=$(mktemp)
  sums=$(mktemp)
  curl -fsSL -o "$tmp" https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp
  curl -fsSL -o "$sums" https://github.com/yt-dlp/yt-dlp/releases/latest/download/SHA2-256SUMS
  expected=$(awk '$2 == "yt-dlp" {print $1; exit}' "$sums")
  actual=''
  if command -v sha256sum >/dev/null 2>&1; then
    actual=$(sha256sum "$tmp" | awk '{print $1}')
  elif command -v shasum >/dev/null 2>&1; then
    actual=$(shasum -a 256 "$tmp" | awk '{print $1}')
  fi
  if [ -z "$expected" ] || [ "$expected" != "$actual" ]; then
    rm -f "$tmp" "$sums"
    die "yt-dlp checksum verification failed; install it manually from https://yt-dlp.org"
  fi
  as_root install -m 0755 "$tmp" /usr/local/bin/yt-dlp
  rm -f "$tmp" "$sums"
}

install_native_deps() {
  [ "$INSTALL_DEPS" -eq 1 ] || return 0
  if command -v ffmpeg >/dev/null 2>&1 && command -v yt-dlp >/dev/null 2>&1 && command -v aria2c >/dev/null 2>&1; then
    log "ffmpeg, aria2 and yt-dlp already present"
    return 0
  fi
  log "Installing ffmpeg, aria2 + yt-dlp for link imports..."
  if command -v apt-get >/dev/null 2>&1; then
    as_root apt-get update
    as_root apt-get install -y --no-install-recommends ffmpeg aria2 python3 curl ca-certificates
    install_yt_dlp
  elif command -v dnf >/dev/null 2>&1; then
    as_root dnf install -y ffmpeg aria2 python3 curl ca-certificates || warn "ffmpeg may be unavailable in this repository"
    install_yt_dlp
  elif command -v yum >/dev/null 2>&1; then
    as_root yum install -y ffmpeg aria2 python3 curl ca-certificates || warn "ffmpeg may be unavailable in this repository"
    install_yt_dlp
  elif command -v brew >/dev/null 2>&1; then
    brew install ffmpeg aria2 yt-dlp || warn "install ffmpeg, aria2 and yt-dlp manually for link imports"
  else
    warn "no supported package manager; install ffmpeg and yt-dlp manually for YouTube imports"
  fi
}

render_unit() {
  tmp=$(mktemp)
  awk -v user="$SERVICE_USER" -v group="$SERVICE_GROUP" -v workdir="$INSTALL_DIR" \
      -v envfile="$ENV_FILE" -v startexec="$INSTALL_DIR/bin/resona-server" \
      -v rw="$DATA_DIR" -v ro="$MEDIA_DIR" '
    /^User=/              { print "User=" user; next }
    /^Group=/             { print "Group=" group; next }
    /^WorkingDirectory=/  { print "WorkingDirectory=" workdir; next }
    /^EnvironmentFile=/   { print "EnvironmentFile=-" envfile; next }
    /^ExecStart=/         { print "ExecStart=" startexec; next }
    /^ReadWritePaths=/    { print "ReadWritePaths=" rw; next }
    /^ReadOnlyPaths=/     { print "ReadOnlyPaths=" ro; next }
    { print }
  ' "$UNIT_SOURCE" > "$tmp"
  as_root install -m 0644 "$tmp" "$UNIT_PATH"
  rm -f "$tmp"
}

ensure_user() {
  if id -u "$SERVICE_USER" >/dev/null 2>&1; then
    log "service user '$SERVICE_USER' already exists"
    return 0
  fi
  if [ "$DRY_RUN" -eq 1 ]; then
    log "[dry-run] create system user '$SERVICE_USER' with home $DATA_DIR"
    return 0
  fi
  log "Creating system user '$SERVICE_USER'..."
  if command -v useradd >/dev/null 2>&1; then
    as_root useradd --system --home-dir "$DATA_DIR" --shell /usr/sbin/nologin --user-group "$SERVICE_USER" \
      || as_root useradd --system --home-dir "$DATA_DIR" --shell /usr/sbin/nologin "$SERVICE_USER"
  elif command -v adduser >/dev/null 2>&1; then
    as_root adduser --system --home "$DATA_DIR" --no-create-home --group "$SERVICE_USER"
  else
    die "cannot create system user '$SERVICE_USER' on this platform"
  fi
}

uninstall() {
  guard_dir "$INSTALL_DIR"
  log "Uninstalling Resona Server..."
  if [ "$SYSTEMD" -eq 1 ] && [ "$NO_SERVICE" -eq 0 ]; then
    if systemctl is-active --quiet "$SERVICE" 2>/dev/null; then as_root systemctl stop "$SERVICE"; fi
    if systemctl is-enabled --quiet "$SERVICE" 2>/dev/null; then as_root systemctl disable "$SERVICE"; fi
    as_root rm -f "$UNIT_PATH"
    as_root rm -f /usr/local/bin/resona-reset-password
    as_root systemctl daemon-reload
  fi
  as_root rm -rf "$INSTALL_DIR"
  if [ "$PURGE_DATA" -eq 1 ]; then
    guard_dir "$DATA_DIR"
    guard_dir "$CONFIG_DIR"
    as_root rm -rf "$DATA_DIR" "$CONFIG_DIR"
    log "Data and config directories removed."
  else
    log "Kept $DATA_DIR and $CONFIG_DIR (use --purge-data to delete them)."
  fi
  log "Uninstall complete."
}

detect_systemd

for dir in "$INSTALL_DIR" "$DATA_DIR" "$CONFIG_DIR"; do guard_dir "$dir"; done

if [ "$(id -u)" -ne 0 ] && [ "$DRY_RUN" -eq 0 ] && ! command -v sudo >/dev/null 2>&1; then
  die "run as root or install sudo (privileged steps need it)"
fi

if [ "$UNINSTALL" -eq 1 ]; then
  uninstall
  exit 0
fi

# Preserve existing configuration on upgrades unless the caller overrode it.
[ "$HOST_SET" -eq 0 ]  && HOST=$(env_value RESONA_HOST "$HOST")
[ "$PORT_SET" -eq 0 ]  && PORT=$(env_value RESONA_PORT "$PORT")
[ "$DATA_SET" -eq 0 ]  && DATA_DIR=$(env_value RESONA_DATA_DIR "$DATA_DIR")
[ "$MEDIA_SET" -eq 0 ] && MEDIA_DIR=$(env_value RESONA_SCAN_ROOTS "$MEDIA_DIR")
[ "$USER_SET" -eq 0 ]  && ADMIN_USER=$(env_value RESONA_ADMIN_USER "$ADMIN_USER")
ENV_FILE="$CONFIG_DIR/resona.env"
guard_dir "$DATA_DIR"
if [ "$(env_value RESONA_RESET_ADMIN_PASSWORD 0)" = "1" ]; then
  warn "RESONA_RESET_ADMIN_PASSWORD=1 is set; remove it from $ENV_FILE after the reset."
fi

case "$PORT" in
  ''|*[!0-9]*) die "invalid port: $PORT" ;;
esac
[ "$PORT" -gt 0 ] && [ "$PORT" -lt 65536 ] || die "port must be between 1 and 65535"

check_java

if [ -n "$DIST_DIR" ]; then
  [ -x "$DIST_DIR/bin/resona-server" ] && [ -d "$DIST_DIR/lib" ] \
    || die "$DIST_DIR is not an installDist directory (missing bin/resona-server or lib/)"
else
  [ -x "$REPO_ROOT/gradlew" ] || die "run $PROGRAM from the repository or pass --dist-dir DIR"
  [ "$DRY_RUN" -eq 0 ] || die "--dry-run requires --dist-dir DIR"
  log "Building server distribution (RESONA_SERVER_ONLY=1)..."
  (cd "$REPO_ROOT" && RESONA_SERVER_ONLY=1 ./gradlew :server:server:installDist)
  DIST_DIR="$REPO_ROOT/server/server/build/install/resona-server"
fi

install_native_deps
ensure_user

if [ "$SYSTEMD" -eq 1 ] && [ "$NO_SERVICE" -eq 0 ] && [ "$DRY_RUN" -eq 0 ]; then
  if systemctl is-active --quiet "$SERVICE" 2>/dev/null; then
    log "Stopping $SERVICE before upgrade..."
    as_root systemctl stop "$SERVICE"
  fi
fi

log "Installing $DIST_DIR -> $INSTALL_DIR"
as_root rm -rf "$INSTALL_DIR"
as_root install -d -m 0755 "$INSTALL_DIR"
as_root cp -a "$DIST_DIR/." "$INSTALL_DIR/"

SERVICE_GROUP=$(id -gn "$SERVICE_USER" 2>/dev/null || printf '%s' "$SERVICE_USER")
log "Preparing $DATA_DIR, $CONFIG_DIR and $MEDIA_DIR"
as_root install -d -o "$SERVICE_USER" -g "$SERVICE_GROUP" -m 0750 "$DATA_DIR"
as_root install -d -m 0700 "$CONFIG_DIR"
if [ ! -d "$MEDIA_DIR" ]; then
  as_root install -d -m 0755 "$MEDIA_DIR"
fi

admin_pass=''
if [ ! -f "$ENV_FILE" ]; then
  if [ -n "${RESONA_ADMIN_PASSWORD:-}" ]; then
    admin_pass=$RESONA_ADMIN_PASSWORD
  elif [ "$DRY_RUN" -eq 0 ] && [ -t 0 ]; then
    while :; do
      printf 'Admin password for %s (8+ characters; empty = create the account in your browser): ' "$ADMIN_USER"
      read -rs admin_pass
      printf '\n'
      [ -n "$admin_pass" ] || break
      [ "${#admin_pass}" -ge 8 ] && [ "$admin_pass" != "change-me" ] && break
      warn "use at least 8 characters (the server refuses weak admin passwords)"
    done
  fi
  [ -n "$admin_pass" ] || create_in_browser=1
fi

log "Writing $ENV_FILE"
ensure_env_key RESONA_HOST "$HOST" "$ENV_FILE"
ensure_env_key RESONA_PORT "$PORT" "$ENV_FILE"
ensure_env_key RESONA_DATA_DIR "$DATA_DIR" "$ENV_FILE"
ensure_env_key RESONA_SCAN_ROOTS "$MEDIA_DIR" "$ENV_FILE"
ensure_env_key RESONA_ADMIN_USER "$ADMIN_USER" "$ENV_FILE"
if [ "${LINK_IMPORT:-0}" -eq 1 ]; then
  ensure_env_key RESONA_ENABLE_LINK_IMPORT 1 "$ENV_FILE"
fi
if [ -n "$admin_pass" ]; then
  ensure_env_key RESONA_ADMIN_PASSWORD "$admin_pass" "$ENV_FILE"
fi

# Forgotten username or password: a one-time recovery link, made as the service user.
install_reset_helper() {
  tmp=$(mktemp)
  cat > "$tmp" <<HELPER
#!/bin/sh
# Resona Server: one-time link to reset a forgotten username or password.
set -e
[ "\$(id -u)" -eq 0 ] || exec sudo "\$0" "\$@"
set -a; . "$ENV_FILE"; set +a
cmd="$INSTALL_DIR/bin/resona-server --recovery-code --data-dir \$RESONA_DATA_DIR --port \$RESONA_PORT"
if command -v runuser >/dev/null 2>&1; then exec runuser -u "$SERVICE_USER" -- \$cmd
else exec su -s /bin/sh "$SERVICE_USER" -c "\$cmd"; fi
HELPER
  as_root install -m 0755 "$tmp" /usr/local/bin/resona-reset-password
  rm -f "$tmp"
}
if [ "$DRY_RUN" -eq 1 ]; then
  log "[dry-run] install /usr/local/bin/resona-reset-password"
else
  install_reset_helper
fi

if [ "$SYSTEMD" -eq 1 ] && [ "$NO_SERVICE" -eq 0 ]; then
  [ -f "$UNIT_SOURCE" ] || die "missing $UNIT_SOURCE"
  log "Installing systemd unit $UNIT_PATH"
  render_unit
  as_root systemctl daemon-reload
  as_root systemctl enable "$SERVICE"
  as_root systemctl restart "$SERVICE"

  if [ "$DRY_RUN" -eq 0 ] && command -v curl >/dev/null 2>&1; then
    ok=0
    i=0
    while [ "$i" -lt 15 ]; do
      if curl -fsS "http://127.0.0.1:$PORT/health" >/dev/null 2>&1; then ok=1; break; fi
      i=$((i + 1))
      sleep 1
    done
    if [ "$ok" -eq 1 ]; then
      log "Health check OK."
    else
      warn "Health check did not pass; see: journalctl -u $SERVICE -n 50"
    fi
  fi
elif [ "$NO_SERVICE" -eq 0 ]; then
  warn "systemd not available; start the server manually:"
  printf '  %s/bin/resona-server --host %s --port %s --data-dir %s --scan-root %s\n' \
    "$INSTALL_DIR" "$HOST" "$PORT" "$DATA_DIR" "$MEDIA_DIR"
fi

log "Install complete."
printf '  Player:   http://%s:%s/\n' "$HOST" "$PORT"
printf '  Dashboard: http://%s:%s/dashboard\n' "$HOST" "$PORT"
printf '  Config:   %s\n  Data:     %s\n  Media:    %s\n' "$ENV_FILE" "$DATA_DIR" "$MEDIA_DIR"
if [ "${create_in_browser:-0}" -eq 1 ]; then
  log "Next: open http://localhost:$PORT/ on this machine (or over the local network / an SSH tunnel)"
  log "      and create your admin account. Nobody can sign in until you do."
fi
printf '  Forgot a username or password?  sudo resona-reset-password\n'
if [ "$HOST" = "0.0.0.0" ]; then
  warn "Server listens on all interfaces over plain HTTP. Put a TLS reverse proxy in front of it."
fi
