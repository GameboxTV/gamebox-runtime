# GameBox Flash Runtime (`com.gamebox.runtime.flash`)

> A headless, launcher-hidden Android TV Flash runtime built on Mozilla Fennec 47.0 with gamepad-to-keyboard remapping, analog-stick/D-pad mouse emulation, and host IPC control.

面向 Android TV（Android 4.4 / `armeabi-v7a`）的外部 Flash 运行时容器。基于官方原版 Fennec 47.0 通过幂等补丁进行去品牌、桌面隐身、全屏化、手柄多玩家映射及虚拟鼠标指针改造，供前端启动器按 [docs/runtime-protocol.md](docs/runtime-protocol.md) 拉起单局 SWF 游戏。

---

## 运行前提与适用范围

- **外部插件依赖**：本运行时 **不包含** Adobe Flash Player 二进制。目标设备必须已安装兼容的 `com.adobe.flashplayer`（例如 Android 4.x 用的 Adobe Flash Player 11.1 APK，`armeabi-v7a`），Fennec 才能通过 `android.webkit.PLUGIN` 发现并加载它。
- **目标系统**：主要面向 **Android 4.4 (`armeabi-v7a`)** 电视盒子 / 机顶盒。底包声明 `targetSdkVersion=23`，而 Adobe Flash `11.1` 原生 `.so` 包含 `TEXTREL`（Android 4.4 系统 linker 允许加载；Android 6.0+ 若启用严格检查需自行在补丁中将 `targetSdkVersion` 降为 `22`）。
- **定位边界**：只负责运行单个 SWF 会话、指针绘制与输入路由，不内置游戏列表、封面、本地键位持久化或宿主 UI。

---

## 手柄与遥控器交互速查

- **启动默认**：默认进入 **Mouse Mode**（主题色光标居中，方便直接点击 Flash 游戏开始按钮）。
- **`SELECT`（109）**：在 **Mouse Mode** ⇄ **Keys Mode** 之间切换，并向宿主发送 `mode` 事件。
- **`GUIDE`（110） / `MENU`（82）**：无动画打开宿主暂停菜单（`FlashMenuActivity`）。
- **`BACK`（4） / `HOME`（3） / `APP_SWITCH`（187）**：运行期拦截吞掉，防止游戏中误触退出到桌面。
- **Mouse Mode 操作**：方向键或左摇杆移动指针，`A` 左键点击、`B` 右键点击；`X/Y/L1/R1` 等其余按键仍可触发 `gb.keymap` 映射。
- **Keys Mode / 未命中兜底**：优先匹配 0-based `gb.keymap` 三元组（`1P`–`4P` 热插拔独立槽位）；未命中时仅放行方向键、`ENTER`、`SPACE`，其余未映射键吞掉。

---

## 快速开始

工具链（JDK、`android-sdk`、`apktool`、`baksmali` 以及 Fennec 47.0 原版底包）全部由 [mise](https://mise.jdx.dev/) 在 [mise.toml](mise.toml) + [mise.lock](mise.lock) 中声明和校验。

```bash
# 1. 安装项目工具链与 Fennec 47.0 底包（自动按 mise.lock 校验）
mise install

# 2. 运行离线纯 JVM 单测 + 补丁语法校验（<1s，无需设备与 Android SDK）
mise run test

# 3. 全量构建（解包底包 -> Java->smali -> 幂等打补丁 -> 回编 -> zipalign + apksigner）
mise run build:clean

# 4. 增量构建（已有 build/fennec 时直接重编 Java 并重打补丁）
mise run build

# 5. 装包并在设备上跑按键/崩溃回归（按需指定设备序列号与测试 SWF 路径）
export ADB_SERIAL=<device-ip-or-serial>
mise exec -- adb -s "$ADB_SERIAL" install -r out/runtime.apk
SWF=file:///sdcard/path/to/game.swf mise run verify
```

> 提示：本地开发可将 `ADB_SERIAL`、`SWF` 或正式签名 `KEYSTORE` 配置写入被 `.gitignore` 忽略的 `mise.local.toml`，避免污染主配置。

---

## 文档导航

- 宿主通信协议：[docs/runtime-protocol.md](docs/runtime-protocol.md)
- 目录规范与构建流水线：[docs/structure.md](docs/structure.md)
- 领域词汇表：[GLOSSARY.md](GLOSSARY.md)

---

## 开源协议与第三方声明

- 本仓库中的原创 Java 运行时代码、构建脚本与幂等补丁以 **[MIT License](LICENSE)** 开源。
- 构建期下载的 Mozilla Fennec 47.0 底包受 **Mozilla Public License 2.0 (MPL-2.0)** 约束。
- 运行期外部依赖的 Adobe Flash Player APK 归属 Adobe 所有，本仓库不托管也不分发该软件。
