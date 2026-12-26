#!/usr/bin/env bash
# Starts the jobs the admin tool asked for. The tool (a container, uid dc) only creates an empty file
# /srv/dc/data/host/requests/<job>; dc-run-request.path notices it and runs this script as root, which
# starts the matching systemd service: nothing else is ever executed, whatever the file holds.
# Installed to /usr/local/lib/dc/ by update.sh (root-owned, since the repository is writable by dc).
set -uo pipefail

DATA="${DC_HOST_DATA:-/srv/dc/data}"
DIR="$DATA/host/requests"
LIB="$(dirname "$(readlink -f "$0")")"

# The folder is writable by dc: never follow a link put in its place, or the requests below would be
# deleted wherever it pointed (as root).
if [[ -L "$DATA/host" || -L "$DIR" || ! -d "$DIR" ]]; then
    echo "unsafe or missing requests folder: $DIR" >&2
    exit 1
fi

for path in "$DIR"/*; do
    [[ -e "$path" || -L "$path" ]] || continue
    job="$(basename "$path")"
    rm -f -- "$path"
    case "$job" in
        catalog|predictions|reports|app-canyons|vigilance|tiles|backup) ;;
        *) echo "request ignored: $job" >&2; continue ;;
    esac
    unit="dc-$job.service"
    if ! systemctl cat "$unit" >/dev/null 2>&1; then
        echo "request ignored: $unit is not installed" >&2
        continue
    fi
    if systemctl is-active --quiet "$unit"; then
        echo "$unit already running"
        continue
    fi
    echo "starting $unit"
    systemctl start --no-block "$unit"
done
# So that the page sees the job running without waiting for the next timer.
"$LIB/host-status.sh" || true
