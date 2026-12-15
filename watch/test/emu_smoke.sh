#!/usr/bin/env bash
# Emulator smoke test for the watch app (design/05 §2). Run from anywhere, in Linux/WSL:
#   bash watch/test/emu_smoke.sh
# Needs pebble-tool >= 5.1 with an SDK >= 4.44. Starts the emery emulator if needed.
# Checks levels against known tones, phone->watch settings and permission handling, and saves
# screenshots of every screen to watch/test/out/.
set -u
cd "$(dirname "$0")/.."            # watch/

# pebble-tool installs into ~/.local/bin, which only login shells put on PATH.
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*)
    echo "Run this in WSL/Linux, not Git Bash:  wsl bash watch/test/emu_smoke.sh"; exit 2 ;;
esac
command -v pebble >/dev/null 2>&1 || export PATH="$HOME/.local/bin:$PATH"
if ! command -v pebble >/dev/null 2>&1; then
  echo "pebble-tool not found (looked on PATH and in ~/.local/bin). Install it, then retry."; exit 2
fi
OUT=test/out
mkdir -p "$OUT"
EMU="--emulator emery"
PASS=0
FAIL=0

quiet() { "$@" 2>&1 | grep -v -i "pebble-tool\|uv tool" ; }
shot() { sleep 1.3; pebble screenshot $EMU --no-open "$OUT/$1.png" >/dev/null 2>&1; echo "  screenshot $OUT/$1.png"; }
btn() { for b in "$@"; do pebble emu-button $EMU click "$b" >/dev/null 2>&1; sleep 0.7; done; }
check() { # name actual expected tolerance
  if ! [[ "$2" =~ ^-?[0-9]+$ ]]; then
    FAIL=$((FAIL + 1)); echo "  FAIL $1: no level logged (is the app running and the mic on?)"; return
  fi
  local d=$(( $2 - $3 )); d=${d#-}
  if [ "$d" -le "$4" ]; then PASS=$((PASS + 1)); echo "  PASS $1: $2 (expected $3 +-$4)";
  else FAIL=$((FAIL + 1)); echo "  FAIL $1: $2 (expected $3 +-$4)"; fi
}
# Play a tone and return the last logged 1-s Leq (dB x 10). emu-mic must start before
# `pebble logs` attaches: starting both at once can crash emu-mic (pebble-tool 5.3.0).
leq_for_tone() { # volume_percent
  pebble emu-mic $EMU --volume "$1" --tone 1000 --duration 10 >/dev/null 2>&1 &
  local mic=$!
  sleep 3
  timeout 5 pebble logs $EMU > /tmp/noise_smoke_log.txt 2>&1
  wait $mic
  grep "main.c:.*sec " /tmp/noise_smoke_log.txt | tail -1 | sed -E 's/.* leq (-?[0-9]+) .*/\1/'
}

echo "== build"
if ! pebble build > /tmp/noise_smoke_build.txt 2>&1; then
  cat /tmp/noise_smoke_build.txt; echo "build failed"; exit 1
fi
grep -E "error|warning:|finished" /tmp/noise_smoke_build.txt | grep -v RWX

echo "== install"
if ! pebble install $EMU > /tmp/noise_smoke_install.txt 2>&1; then
  cat /tmp/noise_smoke_install.txt; echo "install failed"; exit 1
fi
grep -i "succeed" /tmp/noise_smoke_install.txt
sleep 2
quiet pebble emu-permission $EMU WatchMicrophone --grant >/dev/null

echo "== reset settings from the 'phone': limit 80 (key 10), offset 120 (key 11), alert on (key 12)"
quiet pebble send-app-message $EMU --int 10=800 11=1200 --uint 12=1 >/dev/null
sleep 1

echo "== levels (1 kHz tone, offset +120 dB)"
check "tone 25%" "$(leq_for_tone 25)" 1049 3   # 20log10(0.25/sqrt2) + 120 = 104.9 dB
shot main_loud
check "tone 5%" "$(leq_for_tone 5)" 910 3      # 91.0 dB

echo "== calibration offset from the phone: 110 dB"
quiet pebble send-app-message $EMU --int 11=1100 >/dev/null
check "tone 5% at offset 110" "$(leq_for_tone 5)" 810 3
echo "== out-of-range offset 9999 is ignored"
quiet pebble send-app-message $EMU --int 11=9999 >/dev/null
check "tone 5% after bad offset" "$(leq_for_tone 5)" 810 3
quiet pebble send-app-message $EMU --int 11=1200 >/dev/null

echo "== screens"
btn select down down down select; shot info; btn back
btn down; shot history_5min; btn down; shot history_1min; btn back
btn select; shot action_menu; btn down down select; shot limit_menu; btn back back

echo "== permission revoked -> error screen, grant + SELECT -> running"
quiet pebble emu-permission $EMU WatchMicrophone --deny >/dev/null
shot error_permission
quiet pebble emu-permission $EMU WatchMicrophone --grant >/dev/null
btn select
check "level after retry" "$(leq_for_tone 25)" 1049 3

echo
echo "$PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
