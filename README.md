# GameBox Flash Runtime

> A headless, launcher-hidden Android TV runtime for Flash SWF games, built on Mozilla Fennec 47.0 with multi-player gamepad remapping, analog cursor emulation, and host IPC control.

[![CI](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml/badge.svg)](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Android API 19+](https://img.shields.io/badge/Android-4.4%20%2F%20API%2019%2B-3DDC84?logo=android&logoColor=white)
![ABI armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555555)
![Fennec 47.0](https://img.shields.io/badge/Base-Fennec%2047.0-FF7139?logo=firefox&logoColor=white)
[![Toolchain: mise](https://img.shields.io/badge/Toolchain-mise-7C3AED)](mise.toml)

**English** · [简体中文](README.zh-CN.md)

---

## Overview & Non-Goals

`com.gamebox.runtime.flash` packages stock Mozilla Fennec 47.0 via idempotent patches into a dedicated single-session SWF player designed for TV launchers and living-room gamepads.

- **External Flash plugin required**: This repository does **not** bundle Adobe Flash Player binaries. The target device must have a compatible `com.adobe.flashplayer` package installed, such as Adobe Flash Player 11.1 `armeabi-v7a` for Android 4.x, so Fennec can discover and load it through `android.webkit.PLUGIN`.
- **Target environment**: Built primarily for Android 4.4 `armeabi-v7a` TV boxes and set-top boxes. The patched manifest keeps `targetSdkVersion=23` from the Fennec 47.0 base APK while Adobe Flash `11.1` native `.so` libraries contain `TEXTREL` relocations; Android 4.4 loads them directly, whereas Android 6.0 and newer require lowering `targetSdkVersion` to `22` in the manifest patch if strict linker checks block loading.
- **Explicit non-goals**: Owns only single-session SWF playback, cursor overlay rendering, and controller input translation. It does not ship game catalogs, cover artwork, per-game keymap persistence, or launcher UI.

---

## How It Works

The build transforms an immutable upstream APK into a focused runtime without checking vendor binaries into Git:

```text
Fennec 47.0 Base APK + java/com/gamebox/runtime/*.java + patch/01..05_*.py
    ──▶ build.sh ──▶ out/runtime.apk

Host Launcher
    ── launch Intent: gb.schema / gb.session / gb.gameid / gb.keymap / gb.theme ──▶ KeymapRouter
    ◀─ Broadcast IPC: RUNTIME_COMMAND & RUNTIME_EVENT ──────────────────────────┘
```

1. **Pure-JVM core**: [InputSession.java](java/com/gamebox/runtime/InputSession.java) and [SlotTable.java](java/com/gamebox/runtime/SlotTable.java) have zero Android dependencies so core state transitions and `1P`–`4P` slot assignments run as fast offline unit tests.
2. **Idempotent patches**: Five numbered Python scripts under [patch](patch) debrand providers, strip launcher visibility, collapse browser chrome, enable NPAPI Flash preferences, and hook `BrowserApp`, `GeckoView`, and `LayerView` into [KeymapRouter.java](java/com/gamebox/runtime/KeymapRouter.java).
3. **Theme-aware overlay**: [CursorOverlay.java](java/com/gamebox/runtime/CursorOverlay.java) renders an adaptive mouse cursor driven by D-pad or analog sticks in Mouse Mode.

---

## Controls & Input Modes

Every session starts in **Mouse Mode** with the cursor centered so players can immediately click Flash title screens and start buttons.

| Input | Keycode | Behavior |
|---|---|---|
| `SELECT` | `109` | Toggle between **Mouse Mode** and **Keys Mode**, emitting a `mode` event to the host |
| `GUIDE` / `MENU` | `110` / `82` | Open the host pause menu `FlashMenuActivity` without transition animation |
| `BACK` / `HOME` / `APP_SWITCH` | `4` / `3` / `187` | Intercepted during gameplay to prevent accidental exits to the home launcher |
| D-pad / Left Stick | — | Moves cursor in **Mouse Mode**; resolves `gb.keymap` or arrow passthrough in **Keys Mode** |
| `A` / `B` | — | Left click / right click in **Mouse Mode**; evaluated through `gb.keymap` in **Keys Mode** |
| `X` / `Y` / `L1` / `R1` | — | Evaluated against 0-based `1P`–`4P` triplets from `gb.keymap` in both modes |

In **Keys Mode**, inputs match `gb.keymap` triplets first across hot-pluggable `1P`–`4P` slots; unmatched keys pass through only if they are D-pad directions, `ENTER`, or `SPACE`, while all other unbound keys are swallowed.

---

## Quick Start

All build tools, SDK components, and the checksum-verified Fennec 47.0 base APK are managed by [mise](https://mise.jdx.dev/) through [mise.toml](mise.toml) and [mise.lock](mise.lock).

```bash
# 1. Install toolchain and Fennec 47.0 base APK verified by mise.lock
mise install

# 2. Run offline pure-JVM unit tests and Python patch syntax checks
mise run test

# 3. Run clean full build: unpack -> java2smali -> patch -> rebuild -> zipalign & apksigner
mise run build:clean

# 4. Run incremental build when build/fennec already exists
mise run build

# 5. Deploy to an Android device and run live input/crash regression
export ADB_SERIAL=<device-ip-or-serial>
mise exec -- adb -s "$ADB_SERIAL" install -r out/runtime.apk
SWF=file:///sdcard/path/to/game.swf mise run verify
```

> Store local `ADB_SERIAL`, `SWF`, or release `KEYSTORE` settings in a gitignored `mise.local.toml` file to keep tracked configuration clean.

---

## Documentation & Layout

| Path | Purpose |
|---|---|
| [docs/runtime-protocol.md](docs/runtime-protocol.md) | Launch extras, 0-based `gb.keymap` triplets, `RUNTIME_COMMAND` and `RUNTIME_EVENT` IPC contract |
| [docs/structure.md](docs/structure.md) | Directory boundaries, toolchain versions, build dataflow, and patch order |
| [GLOSSARY.md](GLOSSARY.md) | Canonical domain terminology shared across host and runtime |
| [java/com/gamebox/runtime](java/com/gamebox/runtime) | Java runtime sources covering session state, slot table, cursor overlay, and IPC |
| [patch](patch) | Ordered idempotent Python patches `01_debrand.py` through `05_hooks.py` |
| [test](test) | Offline JDK unit test suite `RuntimeTests.java` |
| [tools](tools) | Build and verification scripts `java2smali.sh`, `test.sh`, and `verify.sh` |

---

## License & Third-Party Notices

- Original Java runtime source code, build scripts, and idempotent patches in this repository are released under the [MIT License](LICENSE).
- The Mozilla Fennec 47.0 base APK fetched at build time is governed by the Mozilla Public License 2.0.
- The external Adobe Flash Player APK required on target devices at runtime belongs to Adobe; this repository neither hosts nor distributes it.
