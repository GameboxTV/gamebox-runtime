#!/usr/bin/env bash
# GameBox Flash Runtime —— 全量构建（解包 -> Java->smali -> 补丁 -> 回编 -> 签名）
# 推荐入口：mise run build / mise run build:clean
# 直接执行：./build.sh [-f]（未激活 mise 环境时自动通过 mise exec 注入工具链）
set -euo pipefail
cd "$(dirname "$0")"

if [ -z "${ANDROID_SDK_ROOT:-}" ] || ! command -v apktool >/dev/null 2>&1; then
    exec mise exec -- "$0" "$@"
fi

exec 2>&1

KEYSTORE="${KEYSTORE:-$HOME/.android/gamebox-debug.keystore}"
KEY_ALIAS="${KEY_ALIAS:-gamebox}"
KEY_PASS="${KEY_PASS:-android}"
BASE_APK="$(mise where http:fennec-base)/fennec-47.0.multi.android-arm.apk"

[ -f "$BASE_APK" ] || { echo "FATAL: missing $BASE_APK (run: mise install)" >&2; exit 1; }

mkdir -p build out

# 1. 解包底包（首次或传 -f）
if [ ! -d build/fennec ] || [ "${1:-}" = "-f" ]; then
    echo "--- apktool d $BASE_APK"
    rm -rf build/fennec
    apktool d -f -o build/fennec "$BASE_APK" >/dev/null
fi

# 2. 编译 Java -> smali
./tools/java2smali.sh

# 3. 顺序执行幂等补丁
for p in patch/[0-9][0-9]_*.py; do
    echo "--- $p"
    python3 "$p"
done

# 4. 回编
echo "--- apktool b"
apktool b build/fennec -o build/unsigned.apk

# 5. 对齐 + 签名
echo "--- zipalign + apksigner"
zipalign -f -p 4 build/unsigned.apk build/aligned.apk
if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KEY_PASS" \
        -keypass "$KEY_PASS" -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 36500 \
        -dname "CN=GameBox Flash Runtime" 2>/dev/null
fi
apksigner sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "pass:$KEY_PASS" --key-pass "pass:$KEY_PASS" \
    --v1-signing-enabled true --v2-signing-enabled true \
    --out out/runtime.apk build/aligned.apk
apksigner verify --print-certs out/runtime.apk | head -3

echo "--- badging"
aapt dump badging out/runtime.apk | grep -E "^package|launchable-activity|sdkVersion|targetSdk" || \
    echo "(no launchable-activity — 桌面隐身 OK)"
echo "OK: out/runtime.apk ($(ls -l out/runtime.apk | awk '{print $5}') bytes)"
