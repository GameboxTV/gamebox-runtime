# GameBox Flash Runtime

> 面向 Android TV 的无界面桌面隐身 Flash 游戏运行时容器，基于 Mozilla Fennec 47.0 通过幂等补丁构建，支持多人手柄映射、摇杆虚拟鼠标与宿主 IPC 控制。

[![CI](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml/badge.svg)](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Android API 19+](https://img.shields.io/badge/Android-4.4%20%2F%20API%2019%2B-3DDC84?logo=android&logoColor=white)
![ABI armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555555)
![Fennec 47.0](https://img.shields.io/badge/Base-Fennec%2047.0-FF7139?logo=firefox&logoColor=white)
[![Toolchain: mise](https://img.shields.io/badge/Toolchain-mise-7C3AED)](mise.toml)

[English](README.md) · **简体中文**

---

## 项目定位与适用范围

`com.gamebox.runtime.flash` 通过幂等补丁将原版 Mozilla Fennec 47.0 改造为专用于电视盒与手柄的单局 SWF 运行时容器。

- **外部插件依赖**：本仓库 **不包含** Adobe Flash Player 二进制。目标设备必须提前安装兼容的 `com.adobe.flashplayer`，例如适用于 Android 4.x 的 Adobe Flash Player 11.1 `armeabi-v7a` APK，Fennec 才能通过 `android.webkit.PLUGIN` 发现并加载插件。
- **目标系统**：主要面向 **Android 4.4 `armeabi-v7a`** 电视盒子与机顶盒。补丁保留了 Fennec 47.0 底包原有的 `targetSdkVersion=23`，而 Adobe Flash `11.1` 原生 `.so` 包含 `TEXTREL`；Android 4.4 系统 linker 允许直接加载，若在启用严格检查的 Android 6.0 及以上系统使用，需自行在清单补丁中将 `targetSdkVersion` 降为 `22`。
- **定位边界**：只负责单局 SWF 运行、虚拟指针绘制与手柄输入路由。不内置游戏列表、封面刮削、本地键位持久化或宿主界面。

---

## 工作原理

构建流水线将不可变上游底包与仓库内源码组合为可安装的运行时 APK，不在 Git 中存放第三方二进制产物：

```text
Fennec 47.0 原版底包 + java/com/gamebox/runtime/*.java + patch/01..05_*.py
    ──▶ build.sh ──▶ out/runtime.apk

宿主启动器
    ── 拉起 Intent：gb.schema / gb.session / gb.gameid / gb.keymap / gb.theme ──▶ KeymapRouter
    ◀─ 广播 IPC：RUNTIME_COMMAND 与 RUNTIME_EVENT ─────────────────────────────┘
```

1. **纯 JVM 核心逻辑**：[InputSession.java](java/com/gamebox/runtime/InputSession.java) 与 [SlotTable.java](java/com/gamebox/runtime/SlotTable.java) 不依赖任何 Android 类库，状态机与 `1P`–`4P` 槽位分配可直接跑离线单测。
2. **幂等补丁链**：[patch](patch) 目录下按序号执行的 Python 补丁依次完成去品牌、隐藏桌面图标、塌陷浏览器顶栏、开启 NPAPI Flash 配置，以及将 `BrowserApp`、`GeckoView` 和 `LayerView` 接入 [KeymapRouter.java](java/com/gamebox/runtime/KeymapRouter.java)。
3. **主题感知指针层**：[CursorOverlay.java](java/com/gamebox/runtime/CursorOverlay.java) 根据宿主传入的主题色渲染虚拟鼠标指针，并在 Mouse Mode 下响应方向键与摇杆移动。

---

## 手柄与遥控器交互

每次启动默认进入 **Mouse Mode**，主题色指针居中显示，方便直接点击 Flash 游戏菜单与开始按钮。

| 按键 | 键值 | 行为说明 |
|---|---|---|
| `SELECT` | `109` | 在 **Mouse Mode** 与 **Keys Mode** 之间切换，并向宿主广播 `mode` 事件 |
| `GUIDE` / `MENU` | `110` / `82` | 无转场动画直接拉起宿主暂停菜单 `FlashMenuActivity` |
| `BACK` / `HOME` / `APP_SWITCH` | `4` / `3` / `187` | 游戏运行期间拦截吞掉，防止误触退出到桌面 |
| 方向键 / 左摇杆 | — | **Mouse Mode** 下移动指针；**Keys Mode** 下按 `gb.keymap` 或方向键兜底规则转发 |
| `A` / `B` | — | **Mouse Mode** 下分别触发鼠标左键与右键点击；**Keys Mode** 下走 `gb.keymap` 映射 |
| `X` / `Y` / `L1` / `R1` | — | 在两种模式下均按 0-based `1P`–`4P` `gb.keymap` 三元组匹配触发 |

在 **Keys Mode** 下，输入按热插拔 `1P`–`4P` 独立槽位优先匹配 `gb.keymap` 三元组；未命中时仅放行方向键、`ENTER` 与 `SPACE`，其余未映射按键全部吞掉。

---

## 快速开始

所有构建工具、Android SDK 组件以及带校验和的 Fennec 47.0 原版底包均由 [mise](https://mise.jdx.dev/) 通过 [mise.toml](mise.toml) 与 [mise.lock](mise.lock) 统一托管。

```bash
# 1. 安装项目工具链并按 mise.lock 校验下载 Fennec 47.0 底包
mise install

# 2. 运行离线纯 JVM 单测与补丁语法校验
mise run test

# 3. 执行全量构建：解包底包 -> java2smali -> 幂等打补丁 -> 回编 -> zipalign 与 apksigner
mise run build:clean

# 4. 已有 build/fennec 目录时执行增量构建
mise run build

# 5. 安装到 Android 设备并执行按键与崩溃回归验证
export ADB_SERIAL=<device-ip-or-serial>
mise exec -- adb -s "$ADB_SERIAL" install -r out/runtime.apk
SWF=file:///sdcard/path/to/game.swf mise run verify
```

> 可将本地 `ADB_SERIAL`、`SWF` 或正式签名 `KEYSTORE` 写入被 `.gitignore` 忽略的 `mise.local.toml`，避免污染主仓库配置。

---

## 文档与目录结构

| 路径 | 职责说明 |
|---|---|
| [docs/runtime-protocol.md](docs/runtime-protocol.md) | 启动 Intent 参数、0-based `gb.keymap` 三元组及 `RUNTIME_COMMAND` / `RUNTIME_EVENT` 通信契约 |
| [docs/structure.md](docs/structure.md) | 目录边界、工具链清单、构建数据流与补丁执行顺序 |
| [GLOSSARY.md](GLOSSARY.md) | 宿主与运行时共用的领域核心词汇表 |
| [java/com/gamebox/runtime](java/com/gamebox/runtime) | 手写 Java 运行时源码，包含纯 JVM 状态机、指针浮层与宿主 IPC |
| [patch](patch) | 按顺序幂等执行的 Python 补丁脚本 `01_debrand.py` 至 `05_hooks.py` |
| [test](test) | 纯 JDK 离线单元测试 `RuntimeTests.java` |
| [tools](tools) | 辅助脚本 `java2smali.sh`、`test.sh` 与 `verify.sh` |

---

## 开源协议与第三方声明

- 本仓库中的原创 Java 运行时源码、构建脚本与幂等补丁采用 [MIT License](LICENSE) 开源。
- 构建阶段下载的 Mozilla Fennec 47.0 原版底包受 Mozilla Public License 2.0 约束。
- 运行阶段在目标设备上所需的外部 Adobe Flash Player APK 归属 Adobe 所有，本仓库既不托管也不分发该软件。
