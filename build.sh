#!/usr/bin/env bash
# GameBox Flash Runtime —— 全量构建（依赖校验 -> 解包 -> Java->smali -> 补丁 -> 回编 -> 签名）
# 用法：
#   ./build.sh       增量（已有 build/fennec 时直接在其上幂等打补丁）
#   ./build.sh -f    强制重新从 .cache/fennec-47.0.multi.android-arm.apk 解包
set -euo pipefail
cd "$(dirname "$0")"
exec 2>&1

SDK="${ANDROID_SDK_ROOT:-$HOME/.local/share/mise/installs/android-sdk/latest}"
BT="$SDK/build-tools/35.0.0"
JDK=$(dirname "$(dirname "$(readlink -f "$(which java)")")")
KEYSTORE="${KEYSTORE:-$HOME/.android/xjfront-debug.keystore}"
APKTOOL=".cache/tools/apktool.jar"
BASE_APK=".cache/fennec-47.0.multi.android-arm.apk"

# 0. 检查依赖
./tools/fetch-deps.sh --check

mkdir -p build out

# 1. 解包底包（首次或传 -f）
if [ ! -d build/fennec ] || [ "${1:-}" = "-f" ]; then
    echo "--- apktool d $BASE_APK"
    rm -rf build/fennec
    java -jar "$APKTOOL" d -f -o build/fennec "$BASE_APK" >/dev/null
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
java -jar "$APKTOOL" b build/fennec -o build/unsigned.apk

# 5. 对齐 + 签名
echo "--- zipalign + apksigner"
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    "$JDK/bin/keytool" -genkeypair -keystore "$KEYSTORE" -storepass android \
        -keypass android -alias xjfront -keyalg RSA -keysize 2048 -validity 36500 \
        -dname "CN=GameBox Flash Runtime" 2>/dev/null
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
    --v1-signing-enabled true --v2-signing-enabled true \
    --out out/runtime.apk build/aligned.apk
"$BT/apksigner" verify --print-certs out/runtime.apk | head -3

echo "--- badging"
"$BT/aapt" dump badging out/runtime.apk | grep -E "^package|launchable-activity|sdkVersion|targetSdk" || \
    echo "(no launchable-activity — 桌面隐身 OK)"
echo "OK: out/runtime.apk ($(ls -l out/runtime.apk | awk '{print $5}') bytes)"
