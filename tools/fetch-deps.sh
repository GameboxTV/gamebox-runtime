#!/usr/bin/env bash
# 检查（并按需从 /tmp 或上游拉取）构建依赖到 .cache/
set -euo pipefail
cd "$(dirname "$0")/.."

CHECK_ONLY=0
if [ "${1:-}" = "--check" ]; then
    CHECK_ONLY=1
fi

mkdir -p .cache/tools

verify_or_fetch() {
    local dest="$1"
    local sha="$2"
    local tmp_fallback="$3"
    local url="$4"

    if [ -f "$dest" ]; then
        local got
        got=$(sha256sum "$dest" | awk '{print $1}')
        if [ "$got" = "$sha" ]; then
            return 0
        fi
        echo "WARN: checksum mismatch for $dest (got $got, want $sha)" >&2
        rm -f "$dest"
    fi

    if [ "$CHECK_ONLY" -eq 1 ]; then
        echo "FATAL: missing $dest (run ./tools/fetch-deps.sh first)" >&2
        exit 1
    fi

    if [ -n "$tmp_fallback" ] && [ -f "$tmp_fallback" ]; then
        local tmp_sha
        tmp_sha=$(sha256sum "$tmp_fallback" | awk '{print $1}')
        if [ "$tmp_sha" = "$sha" ]; then
            echo "copying $tmp_fallback -> $dest"
            cp "$tmp_fallback" "$dest"
            return 0
        fi
    fi

    echo "downloading $url -> $dest"
    curl -fsSL -o "$dest" "$url"
    local got
    got=$(sha256sum "$dest" | awk '{print $1}')
    if [ "$got" != "$sha" ]; then
        rm -f "$dest"
        echo "FATAL: checksum mismatch after downloading $url" >&2
        exit 1
    fi
}

verify_or_fetch \
    ".cache/fennec-47.0.multi.android-arm.apk" \
    "c438c61d3b7e5b82a61e7e4b3a439bdbfbdfd11faf00f06ec33d57fc9bd0a2b9" \
    "" \
    "https://archive.mozilla.org/pub/mobile/releases/47.0/android-api-15/multi/fennec-47.0.multi.android-arm.apk"

verify_or_fetch \
    ".cache/tools/apktool.jar" \
    "56d59c524fc764263ba8d345754d8daf55b1887818b15cd3b594f555d249e2db" \
    "/tmp/apktool.jar" \
    "https://github.com/iBotPeaches/Apktool/releases/download/v2.11.1/apktool_2.11.1.jar"

verify_or_fetch \
    ".cache/tools/baksmali-2.5.2.jar" \
    "1ed236266d7dc4907aade0b19a34f77efac25342b63c8ace52e579039941b389" \
    "/tmp/baksmali-2.5.2.jar" \
    "https://repo1.maven.org/maven2/org/smali/baksmali/2.5.2/baksmali-2.5.2.jar"

verify_or_fetch \
    ".cache/tools/dexlib2-2.5.2.jar" \
    "5a5c8982d8bd7d6e3bb1a0713049e3c78b719ec32b20f6b619885cec30a0dd61" \
    "/tmp/dexlib2-2.5.2.jar" \
    "https://repo1.maven.org/maven2/org/smali/dexlib2/2.5.2/dexlib2-2.5.2.jar"

verify_or_fetch \
    ".cache/tools/util-2.5.2.jar" \
    "4f580a9cff3ebb83cb3fd20bec88e37e4f183796ca652732992611620282daea" \
    "/tmp/util-2.5.2.jar" \
    "https://repo1.maven.org/maven2/org/smali/util/2.5.2/util-2.5.2.jar"

verify_or_fetch \
    ".cache/tools/guava-30.1.1-jre.jar" \
    "44ce229ce26d880bf3afc362bbfcec34d7e6903d195bbb1db9f3b6e0d9834f06" \
    "/tmp/guava-30.1.1-jre.jar" \
    "https://repo1.maven.org/maven2/com/google/guava/guava/30.1.1-jre/guava-30.1.1-jre.jar"

verify_or_fetch \
    ".cache/tools/jcommander.jar" \
    "156be736199c990321d9ff77090b199629cfc9865e2d6c13f7cd291bb1641817" \
    "/tmp/jcommander.jar" \
    "https://repo1.maven.org/maven2/com/beust/jcommander/1.64/jcommander-1.64.jar"

echo "OK  all deps verified in .cache/"
