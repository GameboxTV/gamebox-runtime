# GameBox Flash Runtime (`com.gamebox.runtime.flash`)

面向电视端（Android 4.4 / armeabi-v7a）的外部 Flash 运行时，基于官方 Fennec 47.0 进行去品牌、桌面隐身、全屏化及手柄输入映射改造，供宿主 App（`org.local.gamebox`）按 `docs/runtime-protocol.md` 协议拉起。

## 快速开始

工具链（JDK、`android-sdk`、`apktool`、`baksmali` 以及 Fennec 47.0 原版底包）全部由 [mise](https://mise.jdx.dev/) 在 [mise.toml](mise.toml) + [mise.lock](mise.lock) 中声明和校验，无需手工下载 jar 或维护缓存脚本。

```bash
# 1. 安装项目工具链与底包（自动使用 mise.lock 校验）
mise install

# 2. 全量构建（解包 -> 编译 Java->smali -> 幂等打补丁 -> 回编 -> zipalign + apksigner）
mise run build:clean

# 3. 增量构建（已有 build/fennec 时直接重编 Java 并重打补丁）
mise run build

# 4. 本地纯 JVM 单元测试 + 补丁语法校验（<1s，无需设备与 Android SDK）
mise run test

# 5. 装包并在设备上跑按键/崩溃回归（默认设备由 ADB_SERIAL=10.0.0.210:5555 指定）
mise exec -- adb -s 10.0.0.210:5555 install -r out/runtime.apk
mise run verify
```

## 目录规范

详细目录约定、流水线数据流、补丁职责及 Git 边界见 [docs/structure.md](docs/structure.md)，领域术语定义见 [GLOSSARY.md](GLOSSARY.md)。
