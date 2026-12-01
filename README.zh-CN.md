# GameBox Flash Runtime

> 面向 Android TV 客厅场景的无界面单局 Flash 游戏运行时，基于 Mozilla Fennec 47.0 通过幂等补丁构建，提供多人手柄映射、摇杆虚拟鼠标与宿主 IPC 控制。

[![CI](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml/badge.svg)](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Android API 19+](https://img.shields.io/badge/Android-4.4%20%2F%20API%2019%2B-3DDC84?logo=android&logoColor=white)
![ABI armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555555)
![Fennec 47.0](https://img.shields.io/badge/Base-Fennec%2047.0-FF7139?logo=firefox&logoColor=white)
[![Toolchain: mise](https://img.shields.io/badge/Toolchain-mise-7C3AED)](mise.toml)

[English](README.md) · **简体中文**

---

## 项目概述

`com.gamebox.runtime.flash` 不是一个日常上网用的手机浏览器，而是专供电视盒子桌面启动器调起的**单局外部 Flash 游戏运行时容器**。构建脚本以 Mozilla 官方 Fennec 47.0 ARM 安装包为底座，在打包期间自动去品牌标识、移除桌面入口图标、隐藏浏览框与标签栏、锁定横屏全屏，并将手写的 Java 输入路由与虚拟指针层注入 Gecko 运行链路，让玩家从游戏库点开 SWF 后直接进入全屏手柄游玩状态。

这套架构背后有四个核心取舍：

- **以 Fennec 47.0 为底座**：现代 Android WebView 与 Chromium 早已移除 NPAPI 插件接口，无法挂载原版 Flash 插件；而 Fennec 47.0 ARM 底包保留了对 `android.webkit.PLUGIN` 与 Android 4.x 版 Adobe Flash Player 11.1 的原生支持，既兼容老游戏 ActionScript 行为，又能获得独立进程隔离。
- **外部校验底包加五步幂等补丁**：直接把反编译出来的数万行 smali 与资源塞进仓库既难以审查，也会混杂第三方二进制产物。本仓库只在 [mise.lock](mise.lock) 中锁定官方底包的下载地址与 SHA256 校验和，把所有变更收敛为 [java/com/gamebox/runtime](java/com/gamebox/runtime) 源码与 [patch](patch) 下的五个幂等 Python 脚本，每次构建都能从纯净底包重放。
- **鼠标与按键双模式切换**：大多数网页 Flash 游戏在开局选关、点击开始按钮或跳过说明时需要鼠标点击，进局后才改为方向键与动作键操作。运行时因此默认以 Mouse Mode 启动并将指针居中，进局后按 `SELECT` 即可切至 Keys Mode 生效手柄键位；同时在运行期吞掉 `BACK`、`HOME` 与 `APP_SWITCH`，防止电视用户误触退出到桌面。
- **核心状态机脱离 Android 依赖**：[InputSession.java](java/com/gamebox/runtime/InputSession.java) 与 [SlotTable.java](java/com/gamebox/runtime/SlotTable.java) 不引用任何 `android.*` 类库，使输入状态转换、三元组匹配与 `1P`–`4P` 手柄热插拔规则都能脱离设备与 SDK 在本地 JVM 中秒级完成回归验证。

---

## 适用对象与运行前提

本仓库面向两类协作者，分别对应集成侧与运行时构建侧：

| 使用角色 | 关注重点 | 参考文档 |
|---|---|---|
| **宿主启动器开发者** | 如何通过 Intent 拉起单局游戏、传入 `gb.keymap` 与主题色、在暂停菜单里接收事件与下发控制指令 | [docs/runtime-protocol.md](docs/runtime-protocol.md) |
| **运行时维护与打包者** | 如何初始化构建工具链、改动手写 Java 路由层或 Python 补丁、执行离线单测与真机回归 | [docs/structure.md](docs/structure.md) |

接入或部署前，需要同时满足以下运行前提并遵守职责边界：

- **依赖外部 Flash 插件**：本仓库 **不包含也不分发** Adobe Flash Player 二进制。目标设备必须提前安装兼容的 `com.adobe.flashplayer`，例如适用于 Android 4.x 的 Adobe Flash Player 11.1 `armeabi-v7a` APK，Fennec 才会通过 `android.webkit.PLUGIN` 发现并加载它。
- **目标系统版本**：主要面向 Android 4.4 `armeabi-v7a` 电视盒子与机顶盒。补丁沿用原版底包的 `targetSdkVersion=23`，而 Adobe Flash `11.1` 原生 `.so` 带有 `TEXTREL` 重定位；Android 4.4 系统 linker 可直接放行，若部署在开启严格校验的 Android 6.0 及以上设备且遇到加载失败，需在 [patch/02_manifest.py](patch/02_manifest.py) 中自行将 `targetSdkVersion` 下调为 `22`。
- **单局无状态边界**：遵循“一次启动对应一个 Session”的契约，运行时只负责单局 SWF 运行、主题指针绘制与手柄输入路由，刻意不承担游戏列表、封面刮削、本地键位持久化或宿主 UI，这些状态统一留在宿主启动器一侧管理。

---

## 工作原理与交互机制

在运行期，宿主启动器例如 `org.local.gamebox` 与本运行时 `com.gamebox.runtime.flash` 运行在各自的 Android 进程中，通过显式启动 Intent、定向广播 IPC 与无动画暂停菜单协同：

```text
宿主 Launcher
  │  1. startActivity VIEW: SWF Uri + gb.schema / gb.session / gb.keymap / gb.theme
  ▼
com.gamebox.runtime.flash.App
  │  2. patch/05_hooks.py 将 BrowserApp / GeckoView / LayerView 输入接入 KeymapRouter
  ├──▶ 控制键最高优先级: SELECT 109 切模式 · GUIDE 110 / MENU 82 开暂停菜单 · BACK/HOME/APP_SWITCH 吞掉
  ├──▶ Mouse Mode: 方向键与左摇杆移动 CursorOverlay 并派发悬停指针 · A 左键 / B 右键
  └──▶ Keys Mode: 查 SlotTable 热插拔 1P-4P 槽位匹配 gb.keymap · 未命中仅放行方向键/ENTER/SPACE
  │
  ├──▶ 定向广播 RUNTIME_EVENT 至宿主: 上报 gb.mode 模式切换与 gb.pad 玩家槽位变更
  ├──◀ 接收宿主 HostCommands 定向广播 RUNTIME_COMMAND: 热更新 keymap · 切换 mode · exit 退出
  └──▶ 按 GUIDE / MENU 无动画拉起 FlashMenuActivity，传入 gb.session 与 gb.rom
```

每次拉起游戏默认进入 **Mouse Mode**，指针位于屏幕正中。硬件按键在不同模式下的行为约定如下：

| 按键 | Android 键值 | 运行期行为 |
|---|---|---|
| `SELECT` | `109` | 在 **Mouse Mode** 与 **Keys Mode** 之间切换，自动显隐指针并向宿主发送 `mode` 事件 |
| `GUIDE` / `MENU` | `110` / `82` | 无转场动画拉起宿主暂停菜单 `FlashMenuActivity`，由宿主调整键位或触发退出 |
| `BACK` / `HOME` / `APP_SWITCH` | `4` / `3` / `187` | 游戏期间由运行时吞掉，避免电视遥控器或手柄误触退出到系统桌面 |
| 方向键 / 左摇杆 | 方向键或摇杆轴 | Mouse Mode 下按二次速度曲线移动指针；Keys Mode 下优先走 `gb.keymap`，未定义时直通方向键 |
| `A` / `B` | `96` / `97` | Mouse Mode 下分别触发鼠标左键与右键点击；Keys Mode 下按 `gb.keymap` 规则映射 |
| `X` / `Y` / `L1` / `R1` 等 | 对应手柄键值 | 两种模式下均按 0-based `1P`–`4P` `gb.keymap` 三元组匹配并转为虚拟键盘事件 |

在多人对战场景下，[SlotTable.java](java/com/gamebox/runtime/SlotTable.java) 只为真实物理手柄分配 `1P`–`4P` 槽位；当某支手柄断开时其余玩家槽位号保持不变，重新连接时优先回填最低空闲槽位，保证双打或多打过程中玩家编号不会错位。完整的 Intent extra 字段、广播契约与退出时序说明见 [docs/runtime-protocol.md](docs/runtime-protocol.md)。

---

## 项目结构与文件分布

仓库将工具声明、手写源码、幂等补丁与构建产出严格隔离，避免中间产物污染源码目录：

| 路径 | Git 跟踪 | 说明与定位 |
|---|---|---|
| [mise.toml](mise.toml) 与 [mise.lock](mise.lock) | 是 | 工具链与 Fennec 47.0 底包唯一声明，锁定 JDK、`android-sdk`、`apktool`、`baksmali` 版本与校验和 |
| [java/com/gamebox/runtime](java/com/gamebox/runtime) | 是 | Java 运行时源码真源，包含 `InputSession`、`SlotTable`、`CursorOverlay`、`GamepadPorts`、`HostProtocol`、`HostCommands` 与 `KeymapRouter` |
| [test](test) | 是 | 纯 JDK 离线单元测试 `RuntimeTests.java`，覆盖 `SlotTable` 与 `InputSession` 核心不变量 |
| [patch](patch) | 是 | 按顺序执行的幂等 Python 补丁 `01_debrand.py` 至 `05_hooks.py`，仅修改解包后的构建工作区 |
| [tools](tools) 与 [build.sh](build.sh) | 是 | 构建与验证脚本，包含 `java2smali.sh`、`test.sh` 与设备回归脚本 `verify.sh` |
| [docs](docs) 与 [GLOSSARY.md](GLOSSARY.md) | 是 | 宿主通信协议规范、仓库结构规范与统一领域术语表 |
| `build/` 与 `out/runtime.apk` | 否 | 解包中间产物与最终签名 APK，可随时清理并重新生成 |

---

## 快速开始

所有构建工具、Android SDK 组件与带校验和的 Fennec 47.0 底包都由 [mise](https://mise.jdx.dev/) 托管。首次拉取源码后按顺序执行以下命令即可完成测试、构建与装机验证：

```bash
# 1. 安装工具链并按 mise.lock 校验下载 Mozilla Fennec 47.0 原版底包
mise install

# 2. 运行纯 JVM 离线单测与 Python 补丁语法校验，无需 Android SDK 或设备即可在 1 秒内完成
mise run test

# 3. 首次全量构建：解包底包 -> Java 编译转 smali -> 执行 01-05 幂等补丁 -> 回编 -> zipalign 与签名
mise run build:clean

# 4. 日常增量构建：保留已解包的 build/fennec，仅重编 Java 并重跑补丁
mise run build

# 5. 安装到目标设备，并拉起指定 SWF 执行按键与崩溃回归验证
export ADB_SERIAL=<device-ip-or-serial>
mise exec -- adb -s "$ADB_SERIAL" install -r out/runtime.apk
SWF=file:///sdcard/path/to/game.swf mise run verify
```

> 本地调试时，可把个人的 `ADB_SERIAL`、测试 `SWF` 路径或正式签名 `KEYSTORE` 写进被 `.gitignore` 忽略的 `mise.local.toml`，避免修改仓库默认配置。

---

## 文档与开源协议

- 宿主通信协议与事件细节：[docs/runtime-protocol.md](docs/runtime-protocol.md)
- 目录规范、五步补丁清单与构建数据流：[docs/structure.md](docs/structure.md)
- 宿主与运行时领域词汇表：[GLOSSARY.md](GLOSSARY.md)

开源与第三方版权边界：

- 本仓库中的原创 Java 运行时代码、构建脚本与幂等补丁采用 [MIT License](LICENSE) 开源。
- 构建阶段拉取的 Mozilla Fennec 47.0 原版底包受 Mozilla Public License 2.0 约束。
- 运行阶段在目标设备上使用的外部 Adobe Flash Player APK 版权归 Adobe 所有，本仓库不托管也不分发该软件。
