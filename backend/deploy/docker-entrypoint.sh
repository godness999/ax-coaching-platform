#!/bin/sh
# DEPLOY-1 backend entrypoint. Checks the photo storage directory (API.md 6.7: an existing absolute directory) before the
# server starts, then runs the JVM as the unprivileged user "app".
# Railway mounts volumes as root, so the container starts as root only to create/own the photo directory.
set -eu

fail() {
    echo "[entrypoint] $*" >&2
    exit 1
}

root="${PRODUCT_IMAGE_STORAGE_ROOT:-}"
[ -n "$root" ] || fail "PRODUCT_IMAGE_STORAGE_ROOT is not set (e.g. /data/product-images inside the backend volume)."
case "$root" in
    /*) ;;
    *) fail "PRODUCT_IMAGE_STORAGE_ROOT must be an absolute path: $root" ;;
esac

# On Railway a photo directory outside a volume would be lost on every redeploy: refuse to start instead.
if [ -n "${RAILWAY_PROJECT_ID:-}" ] && [ -z "${RAILWAY_VOLUME_MOUNT_PATH:-}" ]; then
    fail "No volume is attached to this service. Attach one (mount path /data) before deploying."
fi
if [ -n "${RAILWAY_VOLUME_MOUNT_PATH:-}" ]; then
    mount="${RAILWAY_VOLUME_MOUNT_PATH%/}"
    case "$root/" in
        "$mount"/?*) ;;
        *) fail "PRODUCT_IMAGE_STORAGE_ROOT ($root) must be a sub-directory of the volume mount path ($mount)." ;;
    esac
fi

if [ "$(id -u)" = "0" ]; then
    mkdir -p "$root"
    chown app:app "$root"
    chmod 0750 "$root"
    run_as="setpriv --reuid=app --regid=app --init-groups"
else
    mkdir -p "$root" || fail "Cannot create $root."
    run_as=""
fi

# Write check as the user that runs the server.
# shellcheck disable=SC2086
$run_as sh -c 'probe="$1/.write-check-$$" && : > "$probe" && rm -f "$probe"' sh "$root" \
    || fail "$root is not writable by the server user."
echo "[entrypoint] photo storage ready: $root"

# JAVA_OPTS is split on purpose (one option per word).
# shellcheck disable=SC2086
exec $run_as java $JAVA_OPTS -jar /app/app.jar
