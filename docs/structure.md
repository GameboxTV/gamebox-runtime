# 项目结构与构建规范

本文档约定 `gamebox-runtime` 的目录边界、构建数据流与版本控制规则。新增文件或调整构建步骤时必须遵守这里的分工。

---

## 1. 目录职责

| 目录 / 文件 | Git 跟踪 | 职责与边界 |
|---|---|---|
| `build.sh` | ✅ | **唯一构建入口**。按顺序执行依赖检查、解包、Java 编译、补丁、回编与签名。传 `-f` 强制从底包重新解包。 |
| `java/com/gamebox/runtime/` | ✅ | **手写 Java 源码唯一真源**（输入路由、宿主命令接收、插件引导等）。禁止把编译出的 `.class`/`.dex`/`.smali` 放回此处或根目录。 |
| `patch/` | ✅ | **按编号顺序执行的幂等 Python 补丁**（`01_*.py` ~ `05_*.py`）。只读写 `build/fennec/` 与 `build/smali/`，不碰根目录外的文件。 |
| `tools/` | ✅ | 独立工具脚本：`fetch-deps.sh`（依赖拉取与校验）、`java2smali.sh`（Java → smali）、`verify.sh`（设备端回归脚本）。 |
| `docs/`、`README.md` | ✅ | 结构规范与使用说明。 |
| `.cache/` | ❌ | 上游不可变二进制缓存（Fennec 47.0 原版 APK、`apktool.jar`、`baksmali-2.5.2` 相关 jar）。可随时删除并由 `tools/fetch-deps.sh` 恢复。 |
| `build/` | ❌ | 所有构建中间产物（`build/fennec/` 解包目录、`build/java/`、`build/smali/`、`unsigned.apk`、`aligned.apk`）。可随时 `rm -rf build/`。 |
| `out/` | ❌ | 最终可安装 APK（`out/runtime.apk` 及 `out/runtime.apk.idsig`）。 |

---

## 2. 构建数据流

```text
.cache/fennec-47.0.multi.android-arm.apk
    ──(apktool d)──▶ build/fennec/
                          ▲
java/**/*.java            │ (patch/01..05_*.py，全部幂等)
    ──(tools/java2smali.sh)──▶ build/java/ ──▶ build/smali/
                          │
                          ▼
build/fennec/ ──(apktool b)──▶ build/unsigned.apk
              ──(zipalign)───▶ build/aligned.apk
              ──(apksigner)──▶ out/runtime.apk
```

要点：
1. **底包不可变**：任何修改禁止直接手改 `.cache/` 或绕过 `patch/` 手改 `build/fennec/`；必须写成幂等补丁放进 `patch/`。
2. **源码唯一**：Java 逻辑只改 `java/com/gamebox/runtime/*.java`，不要手改 `build/smali/`。
3. **补丁可重入**：所有 `patch/[0-9][0-9]_*.py` 必须保证连续执行多次结果一致（`./build.sh` 不带 `-f` 应可直接重跑）。

---

## 3. 补丁清单与顺序

| 脚本 | 职责 |
|---|---|
| `patch/01_debrand.py` | 替换 `build/fennec/smali/` 中字符串常量 `org.mozilla.firefox` → `com.gamebox.runtime.flash`（避免 ContentProvider 撞权限）。 |
| `patch/02_manifest.py` | 修改 `AndroidManifest.xml`：全局换包名、去 `sharedUserId`、去 `LAUNCHER` 隐身、主 Activity 锁横屏与 `@style/GameboxRuntime` 主题、裁剪 Sync/Telemetry/Update/Stumbler 后台组件。 |
| `patch/03_layout_theme.py` | 向 `res/values/styles.xml` 注入 `@style/GameboxRuntime` 全屏主题，并在 `res/layout/gecko_app.xml` 塌陷/隐藏地址栏、tab 条与进度条。 |
| `patch/04_omni.py` | 重写 `assets/omni.ja` 中的 `defaults/pref/mobile.js`（启用 Flash、关闭崩溃恢复/遥测/更新/首启引导/动态工具栏）。 |
| `patch/05_hooks.py` | 将 `build/smali/com/gamebox/runtime/` 注入 `build/fennec/smali/`，并把 `BrowserApp` / `GeckoView` 的生命周期与按键入口接到 `KeymapRouter`。 |

---

## 4. 上游依赖校验清单

由 `tools/fetch-deps.sh` 校验 SHA256：

- `fennec-47.0.multi.android-arm.apk` (`sha256: c438c61d3b7e5b82a61e7e4b3a439bdbfbdfd11faf00f06ec33d57fc9bd0a2b9`)
- `apktool.jar` 2.11.1 (`sha256: 56d59c524fc764263ba8d345754d8daf55b1887818b15cd3b594f555d249e2db`)
- `baksmali-2.5.2.jar` / `dexlib2-2.5.2.jar` / `util-2.5.2.jar` / `guava-30.1.1-jre.jar` / `jcommander.jar` 1.64（因 apktool 2.11.1 内置的 `com.android.tools.smali.baksmali.Main` 无 `main()` 入口，统一使用 baksmali 2.5.2 `org.jf.baksmali.Main`）

---

## 5. Git 提交约定

- **严禁提交** `.cache/`、`build/`、`out/`、`*.apk`、`*.idsig`、`*.jar`。
- 在修复输入或插件问题时，遵循：**先跑 `./build.sh -f` 验证全量可重编 → 再跑 `./tools/verify.sh` 验证设备端行为 → 最后提交源码与补丁改动**。
