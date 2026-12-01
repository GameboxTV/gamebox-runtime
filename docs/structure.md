# 项目结构与构建规范

本文档约定 `gamebox-runtime` 的目录边界、工具链来源、构建数据流与版本控制规则。

---

## 1. 目录职责

| 目录 / 文件 | Git 跟踪 | 职责与边界 |
|---|---|---|
| `mise.toml` / `mise.lock` | ✅ | **唯一工具链与底包声明**。托管 `java`、`android-sdk`（`d8`/`zipalign`/`apksigner`/`aapt`/`adb`）、`aqua:iBotPeaches/Apktool`、`http:baksmali` 及 `http:fennec-base`（带 SHA256/BLAKE3 校验），并定义 `[env]` 与 `[tasks]`。 |
| `build.sh` | ✅ | 构建主脚本（`mise run build` / `mise run build:clean` 调用；未激活 mise 时会自动通过 `mise exec` 拉起工具链）。 |
| `java/com/gamebox/runtime/` | ✅ | **手写 Java 源码唯一真源**（输入路由、宿主命令接收、插件引导等）。禁止把编译出的 `.class`/`.dex`/`.smali` 放回此处或根目录。 |
| `patch/` | ✅ | **按编号顺序执行的幂等 Python 补丁**（`01_*.py` ~ `05_*.py`）。只读写 `build/fennec/` 与 `build/smali/`，不碰根目录外的文件。 |
| `tools/` | ✅ | 独立脚本：`java2smali.sh`（Java → smali）、`verify.sh`（设备端回归脚本）。 |
| `docs/`、`README.md` | ✅ | 结构规范与使用说明。 |
| `build/` | ❌ | 所有构建中间产物（`build/fennec/` 解包目录、`build/java/`、`build/smali/`、`unsigned.apk`、`aligned.apk`）。可随时 `rm -rf build/`。 |
| `out/` | ❌ | 最终可安装 APK（`out/runtime.apk` 及 `out/runtime.apk.idsig`）。 |

---

## 2. 工具链与底包清单（由 `mise` 托管）

| 工具 / 资产 | 后端与版本 | 用途 |
|---|---|---|
| `java` | `core:java` (`27`) | 提供 `javac`（`--release`/target 8）、`java`、`keytool` |
| `android-sdk` | `vfox:jdx/vfox-android-sdk` (`23.0`) | 提供 `android-35/android.jar`、`d8`、`zipalign`、`apksigner`、`aapt`、`adb` |
| `aqua:iBotPeaches/Apktool` | `aqua` (`2.11.1`) | GitHub release 官方 `apktool` 包装命令（解包/回编） |
| `http:baksmali` | `http` (`2.5.2`, `format=raw`) | 官方 standalone `baksmali-2.5.2.jar`（因 apktool 2.11.1 内置的 `com.android.tools.smali.baksmali.Main` 无 `main()` 入口） |
| `http:fennec-base` | `http` (`47.0`, `format=raw`) | 官方原版 Fennec 47.0 ARM APK（SHA256 校验） |

---

## 3. 构建数据流

```text
$(mise where http:fennec-base)/fennec-47.0.multi.android-arm.apk
    ──(apktool d)──▶ build/fennec/
                          ▲
java/**/*.java            │ (patch/01..05_*.py，全部幂等)
    ──(mise run java2smali)──▶ build/java/ ──▶ build/smali/
                          │
                          ▼
build/fennec/ ──(apktool b)──▶ build/unsigned.apk
              ──(zipalign)───▶ build/aligned.apk
              ──(apksigner)──▶ out/runtime.apk
```

要点：
1. **底包不可变**：任何修改禁止绕过 `patch/` 手改 `build/fennec/`；必须写成幂等补丁放进 `patch/`。
2. **源码唯一**：Java 逻辑只改 `java/com/gamebox/runtime/*.java`，不要手改 `build/smali/`。
3. **补丁可重入**：所有 `patch/[0-9][0-9]_*.py` 必须保证连续执行多次结果一致（`mise run build` 可直接重跑）。

---

## 4. 补丁清单与顺序

| 脚本 | 职责 |
|---|---|
| `patch/01_debrand.py` | 替换 `build/fennec/smali/` 中字符串常量 `org.mozilla.firefox` → `com.gamebox.runtime.flash`（避免 ContentProvider 撞权限）。 |
| `patch/02_manifest.py` | 修改 `AndroidManifest.xml`：全局换包名、去 `sharedUserId`、去 `LAUNCHER` 隐身、主 Activity 锁横屏与 `@style/GameboxRuntime` 主题、裁剪 Sync/Telemetry/Update/Stumbler 后台组件。 |
| `patch/03_layout_theme.py` | 向 `res/values/styles.xml` 注入 `@style/GameboxRuntime` 全屏主题，并在 `res/layout/gecko_app.xml` 塌陷/隐藏地址栏、tab 条与进度条。 |
| `patch/04_omni.py` | 重写 `assets/omni.ja` 中的 `defaults/pref/mobile.js`（启用 Flash、关闭崩溃恢复/遥测/更新/首启引导/动态工具栏）。 |
| `patch/05_hooks.py` | 将 `build/smali/com/gamebox/runtime/` 注入 `build/fennec/smali/`，并把 `BrowserApp` / `GeckoView` 的生命周期与按键入口接到 `KeymapRouter`。 |

---

## 5. Git 提交约定

- **提交** `mise.toml` 与 `mise.lock`（锁住工具链与校验和）。
- **严禁提交** `build/`、`out/`、`*.apk`、`*.idsig`、`mise.local.toml`、`mise.local.lock`。
- 在修复输入或插件问题时，遵循：**先跑 `mise run build:clean` 验证全量可重编 → 再跑 `mise run verify` 验证设备端行为 → 最后提交源码与补丁改动**。
