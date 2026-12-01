#!/usr/bin/env bash
# Java -> smali 工具链（由 mise 提供 javac / android-sdk d8 / baksmali）
#
#   java/com/gamebox/runtime/*.java
#        --javac-------> build/java/classes
#        --d8----------> build/java/dex/classes.dex
#        --baksmali----> build/smali/com/gamebox/runtime/*.smali
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -z "${ANDROID_SDK_ROOT:-}" ] || ! command -v d8 >/dev/null 2>&1; then
    exec mise exec -- "$0" "$@"
fi

COMPILE_SDK="${ANDROID_COMPILE_SDK:-35}"
MIN_API="${ANDROID_MIN_API:-19}"
AJAR="$ANDROID_SDK_ROOT/platforms/android-$COMPILE_SDK/android.jar"
BAKSMALI_JAR="$(mise where http:baksmali)/baksmali-2.5.2.jar"

[ -f "$AJAR" ] || { echo "FATAL: missing $AJAR" >&2; exit 1; }
[ -f "$BAKSMALI_JAR" ] || { echo "FATAL: missing $BAKSMALI_JAR (run: mise install)" >&2; exit 1; }

rm -rf build/java build/smali
mkdir -p build/java/classes build/java/dex build/smali

echo "--- javac"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -bootclasspath "$AJAR" -d build/java/classes \
    $(find java -name '*.java' | sort)

echo "--- d8"
d8 --min-api "$MIN_API" --lib "$AJAR" --output build/java/dex \
    $(find build/java/classes -name '*.class' | sort)

echo "--- baksmali"
java -jar "$BAKSMALI_JAR" d build/java/dex/classes.dex -o build/smali

echo "generated: $(ls build/smali/com/gamebox/runtime/)"
