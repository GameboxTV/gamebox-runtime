# GameBox Flash Runtime (`com.gamebox.runtime.flash`)

面向电视端（Android 4.4 / armeabi-v7a）的外部 Flash 运行时，基于官方 Fennec 47.0 进行去品牌、桌面隐身、全屏化及手柄输入映射改造，供宿主 App（`org.local.gamebox`）按 `docs/runtime-protocol.md` 协议拉起。

## 快速开始

```bash
# 1. 检查或补全 .cache/ 里的底包与工具 jar
./tools/fetch-deps.sh

# 2. 全量构建（解包 -> 编译 Java->smali -> 幂等打补丁 -> 回编 -> zipalign + apksigner）
./build.sh -f

# 3. 装包并在设备上跑按键/崩溃回归（默认设备 10.0.0.210:5555）
adb -s 10.0.0.210:5555 install -r out/runtime.apk
./tools/verify.sh 4 6
```

## 依赖要求

- JDK（提供 `javac` / `keytool`）
- Android SDK（默认读取 `$ANDROID_SDK_ROOT` 或 `~/.local/share/mise/installs/android-sdk/latest`，使用 `platforms/android-35/android.jar`、`cmdline-tools/23.0/bin/d8`、`build-tools/35.0.0/{zipalign,apksigner,aapt}`）
- Python 3
- `curl`、`adb`

## 目录规范

详细目录约定、流水线数据流、补丁职责及 Git 边界见 [docs/structure.md](docs/structure.md)。
