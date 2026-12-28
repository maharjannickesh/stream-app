#!/usr/bin/env bash
# Device loop for the Chromecast with Google TV (wireless adb; set TV_HOST to override 10.0.0.3).
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ADB="$HOME/Library/Android/sdk/platform-tools/adb"
HOST="${TV_HOST:-10.0.0.3}"
export JAVA_HOME="${JAVA_HOME:-$HOME/Library/Java/JavaVirtualMachines/jdk-21.0.12.1+1/Contents/Home}"

# True when something accepts TCP connections on $HOST:$1.
reachable() { nc -z -G 2 "$HOST" "$1" >/dev/null 2>&1; }

# Prints the first port on stdin (one per line) that is open on $HOST.
first_reachable() {
  local p
  while read -r p; do
    reachable "$p" && { echo "$p"; return 0; }
  done
  return 1
}

# Runs `dns-sd "$@"` for $1 seconds and prints what it wrote (no `timeout` on macOS).
dnssd() {
  local secs="$1" out pid; shift
  out="$(mktemp)"
  dns-sd "$@" >"$out" 2>&1 &
  pid=$!
  sleep "$secs"
  kill "$pid" 2>/dev/null
  wait "$pid" 2>/dev/null
  cat "$out"; rm -f "$out"
}

# Prints the _adb-tls-connect port for $HOST. A device can advertise several instances
# (e.g. "name" and "name (2)") with only one port open, so every candidate is probed.
port() {
  local out; out="$(mktemp)"
  "$ADB" mdns services >"$out" 2>&1 &
  local pid=$!
  sleep 6
  kill "$pid" 2>/dev/null
  local p; p="$(awk -v h="$HOST:" '/_adb-tls-connect/ && index($NF,h)==1 {print substr($NF,length(h)+1)}' "$out" | first_reachable)"
  rm -f "$out"
  [ -n "$p" ] && { echo "$p"; return; }
  # adb's own mDNS browser is blind on some Macs; macOS dns-sd still sees the TV.
  # Instance names may contain spaces, so take everything after the service type.
  local name res target
  while IFS= read -r name; do
    res="$(dnssd 3 -L "$name" _adb-tls-connect._tcp local. | grep -oE 'can be reached at [^ ]+:[0-9]+' | head -1)"
    [ -n "$res" ] || continue
    target="${res#can be reached at }"; p="${target##*:}"; target="${target%:*}"
    # Skip instances that belong to another device.
    [ "$target" = "$HOST" ] || dscacheutil -q host -a name "${target%.}" | grep -qxF "ip_address: $HOST" || continue
    reachable "$p" && { echo "$p"; return; }
  done < <(dnssd 4 -B _adb-tls-connect._tcp local. | sed -nE 's/.* Add .*_adb-tls-connect\._tcp\.[[:space:]]+(.*[^[:space:]])[[:space:]]*$/\1/p' | sort -u)
}

# Reuses an already-connected $HOST serial; otherwise discovers the port.
serial() {
  local s; s="$("$ADB" devices | awk -v h="$HOST:" 'index($1,h)==1 && $2=="device" {print $1; exit}')"
  if [ -n "$s" ]; then echo "$s"; return; fi
  local p; p="$(port)"
  [ -n "$p" ] && echo "$HOST:$p"
}

cmd="${1:-}"; shift || true
case "$cmd" in
  port) port ;;
  connect)
    s="$(serial)"
    [ -n "$s" ] || { echo "TV not found (asleep or needs re-pairing)" >&2; exit 1; }
    "$ADB" connect "$s" ;;
  install)
    s="$(serial)"
    [ -n "$s" ] || { echo "TV not found" >&2; exit 1; }
    ( cd "$ROOT" && ANDROID_SERIAL="$s" ./gradlew installDebug -q ) || exit 1
    "$ADB" -s "$s" shell am start -n com.nickesh.streamapp/.MainActivity ;;
  shot)
    name="${1:?usage: tv.sh shot <name>}"
    s="$(serial)"
    [ -n "$s" ] || { echo "TV not found" >&2; exit 1; }
    mkdir -p "$ROOT/shots"
    "$ADB" -s "$s" exec-out screencap -p > "$ROOT/shots/$name.png" ;;
  *)
    echo "usage: tv.sh {port|connect|install|shot <name>}" >&2; exit 2 ;;
esac
