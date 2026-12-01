# GameBox Flash Runtime

> 面向 Android 4.4 等旧款安卓设备的 Flash 游戏运行时容器，基于 Mozilla Fennec 47.0 改造，供游戏桌面直接全屏拉起 SWF 并支持手柄游玩。

[![CI](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml/badge.svg)](https://github.com/GameboxTV/gamebox-runtime/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Android API 19+](https://img.shields.io/badge/Android-4.4%20%2F%20API%2019%2B-3DDC84?logo=android&logoColor=white)
![ABI armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555555)
![Fennec 47.0](https://img.shields.io/badge/Base-Fennec%2047.0-FF7139?logo=firefox&logoColor=white)
[![Toolchain: mise](https://img.shields.io/badge/Toolchain-mise-7C3AED)](mise.toml)

[English](README.md) · **简体中文**

---

## 项目简介

`com.gamebox.runtime.flash` 是配套游戏桌面与启动器使用的 **Flash 游戏运行容器**。它以 Mozilla Fennec 47.0 为底座，隐藏桌面图标、移除地址栏和标签页、锁定横屏全屏，并加入虚拟鼠标与手柄按键映射，让外部桌面点击 SWF 后直接全屏开玩。

几处核心设计原因：

- **选用 Fennec 47.0**：新版 Android WebView 与 Chrome 已移除 Flash 插件支持，而 Fennec 47.0 仍可调用系统里安装的 Adobe Flash Player 11.1，兼容老式安卓设备上的绝大多数 Flash 游戏。
- **源码与脚本分离打包**：仓库只在 [mise.lock](mise.lock) 记录官方底包的下载与校验信息，把改动拆为 Java 源码与打包脚本，构建时直接从原版包生成 APK，避免把庞大的反编译产物放进 Git。
- **鼠标与按键双模式**：多数 Flash 游戏开局要先用鼠标点“开始”或选关，进局后才改用手柄操作。运行时因此默认打开鼠标模式，按 `SELECT` 即可切换为按键模式；同时游戏期间拦掉系统返回键与主页键，防止误触退出。

---

## 适用场景与运行前提

主要面向两类协作者：

- **桌面或启动器开发者**：通过 Intent 传入 SWF 路径、按键配置与光标颜色，并接入暂停菜单与状态通知，协议细节见 [docs/runtime-protocol.md](docs/runtime-protocol.md)。
- **维护与打包者**：调整手柄映射、修改系统兼容设置，或自行编译 `out/runtime.apk`。

使用前需满足以下前提：

- **外置 Flash 插件**：本容器不包含 Adobe Flash Player，设备需已安装兼容的 `com.adobe.flashplayer`，例如 Android 4.x 用的 Adobe Flash Player 11.1 `armeabi-v7a` 安装包。
- **Android 版本区分**：主要为 **Android 4.4** 老旧设备打造，适合旧款电视盒子、机顶盒与老平板，系统可直接加载 Flash 11.1 原生 `.so`。若部署在 **Android 6.0 及以上** 设备并遇到 `.so` 的 `TEXTREL` 加载拦截，可在 [patch/02_manifest.py](patch/02_manifest.py) 把 `targetSdkVersion` 设为 `22` 后重新打包。
- **功能边界**：只负责运行当前这一局 SWF、显示光标和转发手柄输入；游戏列表、封面、键位保存和暂停菜单界面均由外部桌面承担。

---

## 操作方式与通信机制

外部桌面例如 `org.local.gamebox` 传入 SWF 路径、会话 ID、玩家键位与光标颜色后，双方在运行期通过 Android 广播同步模式切换与手柄连接状态。

每局默认进入 **鼠标模式**，光标居中显示：

| 按键 | 键值 | 行为说明 |
|---|---|---|
| `SELECT` | `109` | 在鼠标模式与按键模式之间切换，并广播通知外部桌面 |
| `GUIDE` / `MENU` | `110` / `82` | 无动画拉起外部桌面暂停菜单 `FlashMenuActivity` |
| `BACK` / `HOME` / `APP_SWITCH` | `4` / `3` / `187` | 游戏期间直接拦掉，防止误按退回系统桌面 |
| 方向键 / 左摇杆 | 方向键或摇杆轴 | 鼠标模式下移动屏幕光标；按键模式下按映射表转换，未映射时保留方向键 |
| `A` / `B` | `96` / `97` | 鼠标模式下分别模拟左键与右键点击；按键模式下按 `gb.keymap` 转发 |
| `X` / `Y` / `L1` / `R1` 等 | 手柄按钮 | 两种模式下都可按 `1P`–`4P` 配置映射为键盘按键 |

多手柄游玩时按物理连接顺序分配 `1P`–`4P`，中途断开不会打乱其余玩家的编号，重连会补回最靠前的空位。按键模式下优先匹配映射表，未命中的键只放行方向键、`ENTER` 与 `SPACE`。详细字段与广播定义见 [docs/runtime-protocol.md](docs/runtime-protocol.md)。

---

## 目录说明

| 路径 | 用途 |
|---|---|
| [mise.toml](mise.toml) 与 [mise.lock](mise.lock) | 管理 JDK、Android SDK、打包工具与 Fennec 47.0 底包的下载及校验 |
| [java/com/gamebox/runtime](java/com/gamebox/runtime) | 手写 Java 代码，包含手柄映射、多人槽位、屏幕光标与桌面通信 |
| [test](test) | 纯 JDK 离线单元测试，不连设备即可验证映射与槽位逻辑 |
| [patch](patch) | 打包改造脚本，负责改包名、删入口图标、藏浏览器界面与挂接输入路由 |
| [tools](tools) 与 [build.sh](build.sh) | 编译、打包、单测与真机回归脚本 |
| [docs](docs) 与 [GLOSSARY.md](GLOSSARY.md) | 通信协议、目录规范与领域词汇表 |
| `build/` 与 `out/runtime.apk` | 构建临时目录与输出安装包，不进 Git，可随时重打 |

---

## 快速开始

工具链与底包由 [mise](https://mise.jdx.dev/) 管理，按顺序执行即可完成构建与验证：

```bash
# 1. 安装工具链并校验下载 Fennec 47.0 原版底包
mise install

# 2. 运行离线单元测试
mise run test

# 3. 完整清理并构建签名后的 out/runtime.apk
mise run build:clean

# 4. 修改源码或脚本后的增量构建
mise run build

# 5. 安装到目标设备并跑真机按键与稳定性检查
export ADB_SERIAL=<device-ip-or-serial>
mise exec -- adb -s "$ADB_SERIAL" install -r out/runtime.apk
SWF=file:///sdcard/path/to/game.swf mise run verify
```

---

## 文档与开源协议

- 通信协议规范：[docs/runtime-protocol.md](docs/runtime-protocol.md)
- 目录与构建流程：[docs/structure.md](docs/structure.md)
- 领域词汇表：[GLOSSARY.md](GLOSSARY.md)

授权与第三方说明：

- 本仓库原创 Java 代码、构建脚本与改造脚本采用 [MIT License](LICENSE) 开源。
- 构建阶段下载的 Mozilla Fennec 47.0 原版包遵循 Mozilla Public License 2.0。
- 运行阶段需另外安装的 Adobe Flash Player 版权归 Adobe 所有，本仓库不托管也不分发该软件。
