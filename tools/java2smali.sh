#!/usr/bin/env bash
# Java -> smali 工具链（不依赖 Gradle / NDK）
#
#   java/com/gamebox/runtime/*.java
#        --javac-------> build/java/classes
#        --d8----------> build/java/dex/classes.dex
#        --baksmali----> build/smali/com/gamebox/runtime/*.smali
set -euo pipefail
cd "$(dirname "$0")/.."

SDK="${ANDROID_SDK_ROOT:-$HOME/.local/share/mise/installs/android-sdk/latest}"
AJAR="$SDK/platforms/android-35/android.jar"
D8="$SDK/cmdline-tools/23.0/bin/d8"
JDK=$(dirname "$(dirname "$(readlink -f "$(which java)")")")
TOOLS_DIR=".cache/tools"
BAKSMALI_CP="$TOOLS_DIR/baksmali-2.5.2.jar:$TOOLS_DIR/dexlib2-2.5.2.jar:$TOOLS_DIR/util-2.5.2.jar:$TOOLS_DIR/guava-30.1.1-jre.jar:$TOOLS_DIR/jcommander.jar"

for f in "$AJAR" "$D8" "$TOOLS_DIR/baksmali-2.5.2.jar" "$TOOLS_DIR/dexlib2-2.5.2.jar" \
         "$TOOLS_DIR/util-2.5.2.jar" "$TOOLS_DIR/guava-30.1.1-jre.jar" "$TOOLS_DIR/jcommander.jar"; do
    [ -e "$f" ] || { echo "FATAL: missing $f" >&2; exit 1; }
done

rm -rf build/java build/smali
mkdir -p build/java/classes build/java/dex build/smali

echo "--- javac"
"$JDK/bin/javac" -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -bootclasspath "$AJAR" -d build/java/classes \
    $(find java -name '*.java' | sort)

echo "--- d8"
"$D8" --min-api 19 --lib "$AJAR" --output build/java/dex \
    $(find build/java/classes -name '*.class' | sort)

echo "--- baksmali (2.5.2)"
java -cp "$BAKSMALI_CP" org.jf.baksmali.Main d \
    build/java/dex/classes.dex -o build/smali

echo "generated: $(ls build/smali/com/gamebox/runtime/)"
