#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

if ! command -v adb >/dev/null 2>&1; then
  exec mise exec -- "$0" "$@"
fi

if [[ -z "${ADB:-}" ]]; then
  if [[ -n "${ADB_SERIAL:-}" ]]; then
    ADB="adb -s $ADB_SERIAL"
  else
    ADB="adb"
  fi
fi

PKG="com.gamebox.runtime.flash"
SWF="${SWF:-}"
GAME_ID="${GAME_ID:-FLASH/smoke-test}"
KEY="${1:-4}"          # 4=BACK, 82=MENU, 110=GUIDE, "none"=no key
WAIT_START="${2:-6}"   # seconds to wait before sending key

if [[ -z "$SWF" ]]; then
  echo "Usage: SWF=file:///sdcard/path/to/game.swf [ADB_SERIAL=<serial>] ./tools/verify.sh [KEY] [WAIT_SEC]" >&2
  exit 2
fi

echo "=== [repro] 1. Force-stopping $PKG and clearing logcat ==="
$ADB shell am force-stop "$PKG"
$ADB logcat -c

echo "=== [repro] 2. Starting $SWF ==="
$ADB shell am start \
  -a android.intent.action.VIEW \
  -d "$SWF" \
  -n "$PKG/$PKG.App" \
  --ei gb.schema 1 \
  --es gb.session s-repro-1 \
  --es gb.gameid "$GAME_ID" \
  --eia gb.keymap 0,19,51,0,21,29,0,22,32

echo "=== [repro] 3. Waiting ${WAIT_START}s for Gecko + SWF to load ==="
sleep "$WAIT_START"

PRE_RESUMED="$($ADB shell dumpsys activity activities | grep -m1 'mResumedActivity:' || true)"
echo "Pre-key resumed: $PRE_RESUMED"

if [[ "$KEY" != "none" ]]; then
  echo "=== [repro] 4. Sending keyevent $KEY ==="
  $ADB shell input keyevent "$KEY"
  sleep 2
fi

POST_RESUMED="$($ADB shell dumpsys activity activities | grep -m1 'mResumedActivity:' || true)"
echo "Post-key resumed: $POST_RESUMED"

CRASH_LOG="$($ADB logcat -d -v time | grep -v 'HMW' | grep -E 'KeymapRouter|InputSession|SlotTable|HostProtocol|CrashReporter|reportCrash|GeckoCrashHandler|Fatal|libc|has died' || true)"
echo "=== [repro] Filtered logcat ==="
echo "$CRASH_LOG"

if echo "$POST_RESUMED" | grep -q "CrashReporter"; then
  echo "RESULT: RED (CrashReporter in foreground)"
  exit 1
fi

if echo "$CRASH_LOG" | grep -qE "reportCrash|CrashReporter|Process $PKG.*has died"; then
  echo "RESULT: RED (Crash or process death in logcat)"
  exit 1
fi

if ! echo "$POST_RESUMED" | grep -q "$PKG"; then
  echo "RESULT: RED ($PKG is no longer resumed: $POST_RESUMED)"
  exit 1
fi

echo "RESULT: GREEN ($PKG alive and resumed, no crash)"
exit 0
