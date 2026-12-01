#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

OUT="build/test-classes"
rm -rf "$OUT"
mkdir -p "$OUT"

javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$OUT" \
  java/com/gamebox/runtime/SlotTable.java \
  java/com/gamebox/runtime/InputSession.java \
  test/com/gamebox/runtime/RuntimeTests.java

java -ea -cp "$OUT" com.gamebox.runtime.RuntimeTests
python3 -m py_compile patch/*.py
