#!/usr/bin/env bash
# Writes /srv/dc/data/host/status.json for the admin tool (a container, with no access to systemd or
# docker): the state of the dc-* timers and services, and of the containers. Run as root by
# dc-host-status.timer and by run-request.sh; installed to /usr/local/lib/dc/ by update.sh. Reads
# only, changes nothing.
set -uo pipefail

DATA="${DC_HOST_DATA:-/srv/dc/data}"
OUT="$DATA/host/status.json"
# The containers can write in $DATA: as root, never follow a link they would have put there.
if [[ -L "$DATA/host" ]]; then
    echo "host-status: $DATA/host is a link, nothing written" >&2
    exit 1
fi
mkdir -p "$DATA/host"

iso() {  # "Wed 2026-12-09 12:49:43 UTC" -> 2026-12-09T12:49:43Z ; empty when unset
    local v="$1"
    [[ -z "$v" || "$v" == "n/a" || "$v" == "0" ]] && return 0
    date -u -d "$v" +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || true
}
esc() { printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g' | tr -d '\000-\037'; }
val() { systemctl show "$1" -p "$2" --value 2>/dev/null || true; }
str_or_null() { if [[ -n "$1" ]]; then printf '"%s"' "$(esc "$1")"; else printf 'null'; fi; }
number_or_null() { if [[ "$1" =~ ^[0-9]+$ ]]; then printf '%s' "$1"; else printf 'null'; fi; }
join() { local IFS=,; echo "$*"; }

services=()
while read -r unit _; do
    [[ -n "$unit" ]] || continue
    name="${unit%.service}"
    [[ "$name" == dc-run-request || "$name" == dc-host-status ]] && continue
    services+=("$(printf '{"name":"%s","state":"%s","result":"%s","exitCode":%s,"startedAt":%s,"finishedAt":%s}' \
        "$(esc "$name")" "$(esc "$(val "$unit" ActiveState)")" "$(esc "$(val "$unit" Result)")" \
        "$(number_or_null "$(val "$unit" ExecMainStatus)")" \
        "$(str_or_null "$(iso "$(val "$unit" ExecMainStartTimestamp)")")" "$(str_or_null "$(iso "$(val "$unit" ExecMainExitTimestamp)")")")")
done < <(systemctl list-unit-files 'dc-*.service' --no-legend 2>/dev/null)

timers=()
while read -r unit _; do
    [[ -n "$unit" ]] || continue
    timers+=("$(printf '{"name":"%s","enabled":%s,"active":%s,"lastTriggerAt":%s,"nextAt":%s}' \
        "$(esc "${unit%.timer}")" \
        "$(systemctl is-enabled --quiet "$unit" 2>/dev/null && echo true || echo false)" \
        "$(systemctl is-active --quiet "$unit" 2>/dev/null && echo true || echo false)" \
        "$(str_or_null "$(iso "$(val "$unit" LastTriggerUSec)")")" "$(str_or_null "$(iso "$(val "$unit" NextElapseUSecRealtime)")")")")
done < <(systemctl list-unit-files 'dc-*.timer' --no-legend 2>/dev/null)

containers=()
if command -v docker >/dev/null 2>&1; then
    while IFS=$'\t' read -r name state status; do
        [[ -n "$name" ]] && containers+=("$(printf '{"name":"%s","state":"%s","status":"%s"}' "$(esc "$name")" "$(esc "$state")" "$(esc "$status")")")
    done < <(docker ps -a --filter label=com.docker.compose.project=dcserver \
        --format '{{.Label "com.docker.compose.service"}}	{{.State}}	{{.Status}}' 2>/dev/null)
fi

tmp="$(mktemp "$DATA/host/.status-XXXXXX")"
printf '{"schema":1,"at":"%s","services":[%s],"timers":[%s],"containers":[%s]}\n' \
    "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$(join "${services[@]}")" "$(join "${timers[@]}")" "$(join "${containers[@]}")" > "$tmp"
chmod 644 "$tmp"
mv -f "$tmp" "$OUT"
