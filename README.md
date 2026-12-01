# GameBox Flash Runtime

> A headless, single-session Flash game runtime for Android TV living-room play, built from Mozilla Fennec 47.0 through idempotent patches with multi-player gamepad remapping, analog cursor emulation, and host IPC control.

[![CI](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml/badge.svg)](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Android API 19+](https://img.shields.io/badge/Android-4.4%20%2F%20API%2019%2B-3DDC84?logo=android&logoColor=white)
![ABI armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555555)
![Fennec 47.0](https://img.shields.io/badge/Base-Fennec%2047.0-FF7139?logo=firefox&logoColor=white)
[![Toolchain: mise](https://img.shields.io/badge/Toolchain-mise-7C3AED)](mise.toml)

**English** · [简体中文](README.zh-CN.md)

---

## Overview

`com.gamebox.runtime.flash` is not a general-purpose web browser for everyday browsing; it is a **dedicated single-session Flash game container** launched on demand by an Android TV host launcher. At build time, the packaging pipeline takes stock Mozilla Fennec 47.0 for ARM, strips branding and home-screen launcher visibility, collapses browser toolbars and tab strips, locks landscape fullscreen display, and injects a handwritten Java input router and virtual cursor overlay into the Gecko event path. Players picking an SWF title from the launcher land straight in a fullscreen game session ready for gamepad control without ever seeing browser chrome.

Four core engineering choices shape this design:

- **Built on Mozilla Fennec 47.0**: Modern Android WebView and Chromium removed NPAPI support long ago and can no longer load legacy Flash plugins. Stock Fennec 47.0 for ARM still implements `android.webkit.PLUGIN` against Adobe Flash Player 11.1 for Android 4.x, preserving ActionScript compatibility while isolating each game inside a separate browser process.
- **Checksum-verified base APK plus five idempotent patches**: Checking tens of thousands of lines of decompiled smali and upstream resources into Git obscures real changes and mixes third-party artifacts with original code. Instead, [mise.lock](mise.lock) pins the upstream Fennec 47.0 download URL and SHA256 digest, while all customizations live cleanly in handwritten Java sources under [java/com/gamebox/runtime](java/com/gamebox/runtime) and five idempotent Python scripts under [patch](patch) so every build replays cleanly from stock inputs.
- **Dual Mouse and Keys Modes with navigation protection**: Most browser Flash games require mouse clicks on title screens, player selection, or skip buttons before keyboard or gamepad play begins. Sessions therefore boot into Mouse Mode with a centered cursor, then switch cleanly to Keys Mode on `SELECT` once gameplay starts. During play, `BACK`, `HOME`, and `APP_SWITCH` are swallowed by the runtime so TV remotes or controllers never exit to the Android home screen by accident.
- **Pure-JVM core separated from Android views**: [InputSession.java](java/com/gamebox/runtime/InputSession.java) and [SlotTable.java](java/com/gamebox/runtime/SlotTable.java) carry zero `android.*` imports, letting mode transitions, triplet matching, and hot-plug `1P`–`4P` slot rules run in under a second on a plain local JDK and in CI without an Android SDK or physical device.

---

## Audience & Prerequisites

This repository serves two distinct roles across host integration and runtime maintenance:

| Role | Primary Focus | Reference |
|---|---|---|
| **Host Launcher Integrators** | Launching a session via Intent, passing `gb.keymap` and theme colors, receiving live events, and driving pause-menu commands | [docs/runtime-protocol.md](docs/runtime-protocol.md) |
| **Runtime Maintainers & Builders** | Setting up the toolchain, modifying Java routing hooks or Python patches, running offline unit tests, and verifying on TV hardware | [docs/structure.md](docs/structure.md) |

Before integrating or deploying, review these prerequisites and scope boundaries:

- **External Flash plugin required**: This repository **does not bundle or distribute** Adobe Flash Player binaries. Target devices must already have a compatible `com.adobe.flashplayer` package installed, such as Adobe Flash Player 11.1 `armeabi-v7a` for Android 4.x, so Fennec can discover and mount it via `android.webkit.PLUGIN`.
- **Target Android version**: Primarily built for Android 4.4 `armeabi-v7a` TV boxes and set-top boxes. The patched manifest keeps `targetSdkVersion=23` from stock Fennec 47.0 while Adobe Flash `11.1` native `.so` libraries carry `TEXTREL` relocations; Android 4.4 loads them directly, whereas Android 6.0 and newer require lowering `targetSdkVersion` to `22` inside [patch/02_manifest.py](patch/02_manifest.py) if strict linker checks block loading.
- **Stateless single-session boundary**: Built around the contract of one launch per Session, the runtime owns only SWF execution, cursor rendering, and controller routing. Game libraries, cover artwork, per-game keymap storage, and launcher UI stay deliberately on the host side.

---

## Architecture & Input Controls

At runtime, a host launcher such as `org.local.gamebox` and `com.gamebox.runtime.flash` run in separate Android processes and coordinate via explicit Intents, targeted broadcast IPC, and a transition-free pause menu:

```text
Host Launcher
  │  1. startActivity VIEW: SWF Uri + gb.schema / gb.session / gb.keymap / gb.theme
  ▼
com.gamebox.runtime.flash.App
  │  2. patch/05_hooks.py wires BrowserApp / GeckoView / LayerView into KeymapRouter
  ├──▶ Highest-priority control keys: SELECT 109 toggles mode · GUIDE 110 / MENU 82 opens pause menu · BACK/HOME/APP_SWITCH swallowed
  ├──▶ Mouse Mode: D-pad and left stick move CursorOverlay with hover events · A left-clicks · B right-clicks
  └──▶ Keys Mode: SlotTable maps 1P-4P hot-plug slots to gb.keymap · unmatched keys pass only D-pad, ENTER, and SPACE
  │
  ├──▶ Targeted broadcast RUNTIME_EVENT to host: reports gb.mode switches and gb.pad slot changes
  ├──◀ Receives HostCommands broadcast RUNTIME_COMMAND: hot-reloads keymap · flips mode · exit terminates process
  └──▶ GUIDE / MENU launches FlashMenuActivity without animation, carrying gb.session and gb.rom
```

Every session starts in **Mouse Mode** with the cursor centered on screen. Hardware inputs behave as follows:

| Input | Keycode | Runtime Behavior |
|---|---|---|
| `SELECT` | `109` | Toggles between **Mouse Mode** and **Keys Mode**, shows or hides the cursor, and emits a `mode` event to the host |
| `GUIDE` / `MENU` | `110` / `82` | Opens the host pause menu `FlashMenuActivity` without transition animation for remapping or exit |
| `BACK` / `HOME` / `APP_SWITCH` | `4` / `3` / `187` | Swallowed during gameplay so accidental remote or controller presses never leave the game |
| D-pad / Left Stick | Directional keys or stick axes | Moves the cursor with a quadratic response curve in Mouse Mode; checks `gb.keymap` or passes directional keys in Keys Mode |
| `A` / `B` | `96` / `97` | Triggers left click / right click in Mouse Mode; resolves `gb.keymap` bindings in Keys Mode |
| `X` / `Y` / `L1` / `R1` etc. | Hardware button codes | Matches 0-based `1P`–`4P` triplets from `gb.keymap` in both modes and emits virtual keyboard events |

For multi-player games, [SlotTable.java](java/com/gamebox/runtime/SlotTable.java) assigns `1P`–`4P` slots strictly to physical gamepads. Disconnecting a controller leaves active players in their existing slots rather than shifting everyone down, and reconnecting fills the lowest open slot so `2P` never turns into `1P` mid-match. Full Intent extras, broadcast schemas, and teardown timing live in [docs/runtime-protocol.md](docs/runtime-protocol.md).

---

## Project Layout

Tool definitions, original Java sources, idempotent patches, and generated build outputs are strictly separated so intermediates never pollute tracked source directories:

| Path | Git Tracked | Role & Ownership |
|---|---|---|
| [mise.toml](mise.toml) & [mise.lock](mise.lock) | Yes | Single source of truth for toolchain and Fennec 47.0 base APK versions and checksums |
| [java/com/gamebox/runtime](java/com/gamebox/runtime) | Yes | Handwritten Java runtime sources: `InputSession`, `SlotTable`, `CursorOverlay`, `GamepadPorts`, `HostProtocol`, `HostCommands`, and `KeymapRouter` |
| [test](test) | Yes | Pure-JDK offline unit test suite `RuntimeTests.java` covering `SlotTable` and `InputSession` invariants |
| [patch](patch) | Yes | Ordered idempotent Python scripts `01_debrand.py` through `05_hooks.py` operating only inside the unpacked build workspace |
| [tools](tools) & [build.sh](build.sh) | Yes | Build and verification drivers covering `java2smali.sh`, `test.sh`, and on-device regression script `verify.sh` |
| [docs](docs) & [GLOSSARY.md](GLOSSARY.md) | Yes | Host IPC protocol specification, build dataflow rules, and shared domain terminology |
| `build/` & `out/runtime.apk` | No | Unpacked intermediates and signed output APK, safe to delete and regenerate via `build.sh` |

---

## Quick Start

All build tools, Android SDK components, and the checksum-verified Fennec 47.0 APK are managed by [mise](https://mise.jdx.dev/). Run the commands below in order to bootstrap tools, run tests, build the runtime APK, and verify on hardware:

```bash
# 1. Install the toolchain and fetch the checksum-verified Fennec 47.0 base APK
mise install

# 2. Run pure-JVM unit tests and Python patch syntax checks in under a second
mise run test

# 3. Clean full build: unpack -> compile Java to smali -> apply patches 01-05 -> rebuild -> zipalign & sign
mise run build:clean

# 4. Incremental build reusing existing build/fennec intermediates
mise run build

# 5. Install on an Android TV device and run live input/crash regression against a test SWF
export ADB_SERIAL=<device-ip-or-serial>
mise exec -- adb -s "$ADB_SERIAL" install -r out/runtime.apk
SWF=file:///sdcard/path/to/game.swf mise run verify
```

> Put personal `ADB_SERIAL`, `SWF`, or release `KEYSTORE` overrides in a gitignored `mise.local.toml` file instead of modifying tracked project configuration.

---

## Documentation & Licensing

- Host protocol, Intent extras, and broadcast events: [docs/runtime-protocol.md](docs/runtime-protocol.md)
- Directory layout, patch sequence, and build dataflow: [docs/structure.md](docs/structure.md)
- Shared domain glossary across host and runtime: [GLOSSARY.md](GLOSSARY.md)

Licensing and third-party boundaries:

- Original Java runtime sources, build scripts, and idempotent patches in this repository are licensed under the [MIT License](LICENSE).
- The Mozilla Fennec 47.0 base APK downloaded at build time is governed by the Mozilla Public License 2.0.
- The external Adobe Flash Player APK installed on target devices remains the property of Adobe; this repository neither hosts nor redistributes it.
