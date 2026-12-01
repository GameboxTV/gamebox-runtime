# GameBox Flash Runtime

> A Flash game runtime container built for older Android devices such as Android 4.4 TV boxes, modified from Mozilla Fennec 47.0 so launchers can run SWF games fullscreen with gamepad support.

[![CI](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml/badge.svg)](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Android API 19+](https://img.shields.io/badge/Android-4.4%20%2F%20API%2019%2B-3DDC84?logo=android&logoColor=white)
![ABI armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555555)
![Fennec 47.0](https://img.shields.io/badge/Base-Fennec%2047.0-FF7139?logo=firefox&logoColor=white)
[![Toolchain: mise](https://img.shields.io/badge/Toolchain-mise-7C3AED)](mise.toml)

**English** · [简体中文](README.zh-CN.md)

---

## Overview

`com.gamebox.runtime.flash` is a **Flash game runtime container** designed to pair with game launchers and TV frontends. Built on Mozilla Fennec 47.0, it removes the home-screen launcher icon, hides browser toolbars and tabs, locks landscape fullscreen display, and adds virtual mouse control and gamepad remapping so picking an SWF title opens straight into gameplay.

Key design choices:

- **Based on Fennec 47.0**: Newer Android WebView and Chrome releases removed Flash plugin support, whereas Fennec 47.0 can still load an installed Adobe Flash Player 11.1 package and stays compatible with most web Flash games on older devices.
- **Separated sources and build scripts**: Instead of checking large decompiled browser files into Git, [mise.lock](mise.lock) records the upstream base APK URL and checksum, while customizations live in Java sources and packaging scripts that build a fresh APK on demand.
- **Mouse and Keys dual modes**: Most Flash games need mouse clicks on start screens or menus before switching to controller play. Sessions start in Mouse Mode by default, switch to Keys Mode on `SELECT`, and swallow system Back and Home keys during play to avoid accidental exits.

---

## Audience & Prerequisites

Built for two groups of users:

- **Launcher integrators**: Pass the SWF path, key bindings, and cursor color via Intent, and handle pause menu calls and status broadcasts. See [docs/runtime-protocol.md](docs/runtime-protocol.md).
- **Maintainers and builders**: Customize controller mapping, adjust Android compatibility settings, or build `out/runtime.apk`.

Requirements and version notes:

- **External Flash plugin**: This container does not include Adobe Flash Player. Devices must already have a compatible `com.adobe.flashplayer` package installed, such as Adobe Flash Player 11.1 `armeabi-v7a` for Android 4.x.
- **Android version notes**: Primarily built for **Android 4.4** legacy hardware such as older TV boxes, set-top boxes, and tablets, which load Flash 11.1 native `.so` libraries with `TEXTREL` directly. On **Android 6.0 and newer**, if `.so` loading is blocked by strict linker checks, set `targetSdkVersion` to `22` in [patch/02_manifest.py](patch/02_manifest.py) and rebuild.
- **Scope boundary**: The runtime handles only the active SWF session, on-screen cursor, and controller input routing. Game lists, artwork, saved keymaps, and the pause menu UI belong to the host launcher.

---

## Controls & Host Communication

A host launcher such as `org.local.gamebox` passes the SWF Uri, session ID, player keymap, and cursor theme color at launch, and both processes stay synced via Android broadcasts for mode changes and controller connections.

Every game launches into **Mouse Mode** with the cursor centered on screen:

| Button | Keycode | Behavior |
|---|---|---|
| `SELECT` | `109` | Toggles between Mouse Mode and Keys Mode and notifies the host launcher |
| `GUIDE` / `MENU` | `110` / `82` | Opens the host pause menu `FlashMenuActivity` without transition animation |
| `BACK` / `HOME` / `APP_SWITCH` | `4` / `3` / `187` | Swallowed during play to prevent accidental exits to Android Home |
| D-pad / Left Stick | Directional keys or stick axes | Moves the on-screen cursor in Mouse Mode; applies the keymap in Keys Mode or keeps directional keys when unmapped |
| `A` / `B` | `96` / `97` | Sends left click / right click in Mouse Mode; forwards `gb.keymap` bindings in Keys Mode |
| `X` / `Y` / `L1` / `R1` etc. | Gamepad buttons | Maps `1P`–`4P` buttons to keyboard keys in both modes |

Physical controllers are assigned `1P`–`4P` slots in connection order. Disconnecting one controller keeps remaining players in their slots, and reconnecting fills the earliest open slot. In Keys Mode, configured mappings match first and unmapped keys pass through only for D-pad, `ENTER`, and `SPACE`. Full schemas and broadcast actions are documented in [docs/runtime-protocol.md](docs/runtime-protocol.md).

---

## Repository Layout

| Path | Purpose |
|---|---|
| [mise.toml](mise.toml) & [mise.lock](mise.lock) | Manages JDK, Android SDK, packaging tools, and the checksum-verified Fennec 47.0 base APK |
| [java/com/gamebox/runtime](java/com/gamebox/runtime) | Handwritten Java code for input remapping, player slots, cursor overlay, and host IPC |
| [test](test) | Pure-JDK offline unit tests covering remapping and player slot behavior |
| [patch](patch) | Build scripts that rebrand the package, hide launcher icons/chrome, and wire input hooks |
| [tools](tools) & [build.sh](build.sh) | Build, packaging, unit test, and device verification scripts |
| [docs](docs) & [GLOSSARY.md](GLOSSARY.md) | Host protocol specification, repository structure, and domain glossary |
| `build/` & `out/runtime.apk` | Generated build workspace and signed APK, untracked in Git and safe to rebuild |

---

## Quick Start

All build tools and the base APK are managed by [mise](https://mise.jdx.dev/). Run the commands below to test, build, and verify on a device:

```bash
# 1. Install toolchain and download the verified Fennec 47.0 base APK
mise install

# 2. Run offline unit tests
mise run test

# 3. Clean build a signed out/runtime.apk
mise run build:clean

# 4. Incremental build after editing Java sources or scripts
mise run build

# 5. Install on a target device and run key/crash verification against an SWF file
export ADB_SERIAL=<device-ip-or-serial>
mise exec -- adb -s "$ADB_SERIAL" install -r out/runtime.apk
SWF=file:///sdcard/path/to/game.swf mise run verify
```

---

## Documentation & License

- Host communication protocol: [docs/runtime-protocol.md](docs/runtime-protocol.md)
- Directory layout and build pipeline: [docs/structure.md](docs/structure.md)
- Domain glossary: [GLOSSARY.md](GLOSSARY.md)

Licensing and third-party notices:

- Original Java code, build scripts, and patch scripts in this repository are licensed under the [MIT License](LICENSE).
- The Mozilla Fennec 47.0 base APK fetched during build is governed by the Mozilla Public License 2.0.
- External Adobe Flash Player binaries installed separately on target devices remain the property of Adobe and are neither hosted nor distributed here.
