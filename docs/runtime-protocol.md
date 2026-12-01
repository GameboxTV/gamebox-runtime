# GameBox ↔ Runtime 协议规范（v1）

适用对象：**宿主 Launcher**（如 `org.local.gamebox`）与本外部运行时（`com.gamebox.runtime.flash`）。  
协议源码真源见 [HostProtocol.java](../java/com/gamebox/runtime/HostProtocol.java)，输入状态机见 [InputSession.java](../java/com/gamebox/runtime/InputSession.java)。

设计原则：**一次启动 = 一个会话（Session）、未知字段忽略、运行时不保存游戏业务状态**。

---

## 1. 基础约定

| 约定 | 值 |
|---|---|
| Extra 前缀 | `gb.`（避免与浏览器/系统内置 Intent extra 冲突） |
| 协议版本 | `gb.schema`（`int`，当前 `1`） |
| 目标组件 | 包名 `com.gamebox.runtime.flash`，入口 Activity `com.gamebox.runtime.flash.App` |
| 键位三元组 | `int[]`：`[player, srcKey, dstKey, ...]`，`player` 为 **0-based**（`0=1P, 1=2P, 2=3P, 3=4P`），`srcKey`/`dstKey` 均为 Android `KeyEvent.KEYCODE_*` |
| 主题色 | `#RRGGBB` 或 `#AARRGGBB` 字符串 |

---

## 2. 启动游戏（宿主 → 运行时）

使用 `startActivity` 显式拉起 `com.gamebox.runtime.flash/.App`：
- **Action**: `android.intent.action.VIEW`
- **Data**: SWF 文件 `Uri`（例如 `file:///.../game.swf`）

| Extra | 类型 | 必填 | 说明 |
|---|---|---|---|
| `gb.schema` | `int` | 建议 | 协议版本，当前 `1` |
| `gb.session` | `String` | 建议 | 本次会话 ID，用于关联宿主命令、菜单与运行期事件 |
| `gb.gameid` | `String` | 可选 | 游戏标识（如 `FLASH/<id>`），供日志/诊断使用 |
| `gb.keymap` | `int[]` | 可选 | 键位三元组列表，长度须为 `3` 的倍数；缺省时仅生效控制键、鼠标模式与透传白名单 |
| `gb.theme` | `String` | 可选 | 指针填充色（如 `#E57373`），缺省使用 `#F5A623` |

---

## 3. 宿主命令（宿主 → 运行时）

通过定向广播发送给 [HostCommands.java](../java/com/gamebox/runtime/HostCommands.java)：
- **Action**: `org.local.gamebox.action.RUNTIME_COMMAND`
- **Target**: `intent.setPackage("com.gamebox.runtime.flash")`

| Extra | 类型 | 说明 |
|---|---|---|
| `gb.schema` | `int` | 协议版本（`1`） |
| `gb.session` | `String` | 会话 ID；若宿主与运行时均提供且不相等，运行时将忽略该命令 |
| `gb.cmd` | `String` | 命令名：`mode` \| `keymap` \| `exit` |
| `gb.keymap` | `int[]` | 仅 `gb.cmd="keymap"` 使用；空数组或 `null` 表示清空自定义映射，长度须为 `3` 的倍数 |

### 命令行为
- `mode`：立即在 `mouse` ⇄ `keys` 之间切换输入模式，同步显隐指针并回发 `mode` 事件。
- `keymap`：热更新三元组映射，不重启 Flash 进程。
- `exit`：注销手柄监听、隐藏光标、`finish()` Activity，并在 `400ms` 后结束运行时进程。

---

## 4. 运行时事件与暂停菜单（运行时 → 宿主）

### 4.1 运行期定向广播事件
- **Action**: `org.local.gamebox.action.RUNTIME_EVENT`
- **Target**: `intent.setPackage("org.local.gamebox")`
- 公共字段：`gb.schema=1`、`gb.session`、`gb.event`

| `gb.event` | Payload Extra | 示例值 | 触发时机 |
|---|---|---|---|
| `mode` | `gb.mode` (`String`) | `"mouse"` / `"keys"` | `SELECT` 键或宿主 `mode` 命令切换输入模式时 |
| `pad` | `gb.pad` (`String`) | `"1P 已连接"` / `"2P 已断开"` | 手柄热插拔导致玩家槽位分配变化时 |

### 4.2 暂停菜单拉起
按下手柄 `GUIDE`（110）或遥控器 `MENU`（82）时，运行时无动画拉起宿主菜单 Activity：
- **Component**: `org.local.gamebox / org.local.gamebox.FlashMenuActivity`
- **Flags**: `Intent.FLAG_ACTIVITY_NO_ANIMATION`
- **Extras**: `gb.schema=1`、`gb.session`、`gb.rom`（启动时的 `intent.getDataString()`）

> 注：当前版本由宿主菜单接收 `gb.rom` 并通过 `RUNTIME_COMMAND`（`mode` / `keymap` / `exit`）回控运行时；终态 `Activity.setResult(...)` 尚未在运行时侧启用。

---

## 5. 输入与槽位行为约定

1. **启动默认模式**：每次 `configure(Intent)` 默认进入 **Mouse Mode**，指针居中于屏幕。
2. **控制键优先级最高**（无论当前处于何种模式）：
   - `KEYCODE_BUTTON_MODE` (110) / `KEYCODE_MENU` (82)：打开宿主暂停菜单。
   - `KEYCODE_BUTTON_SELECT` (109)：切换 `mouse` ⇄ `keys`。
   - `KEYCODE_BACK` (4) / `KEYCODE_HOME` (3) / `KEYCODE_APP_SWITCH` (187)：直接吞掉，避免误退回桌面。
3. **Mouse Mode 规则**：
   - `DPAD_*` 方向键与左摇杆 / HAT 轴（死区 `0.20`，最大速度 `520 px/s` 二次曲线）移动鼠标指针，并向内容视图派发 `SOURCE_MOUSE` `ACTION_HOVER_MOVE`。
   - `BUTTON_A` (96) 触发鼠标左键点击，`BUTTON_B` (97) 触发右键点击。
   - `X/Y/L1/R1` 等其余按键仍可继续走 `gb.keymap` 或白名单透传。
4. **Keymap 与透传白名单**：
   - `gb.keymap` 命中时，以 `KeyCharacterMap.VIRTUAL_KEYBOARD` + `SOURCE_KEYBOARD` 派发目标键码。
   - 未命中时，仅放行 `DPAD_UP/DOWN/LEFT/RIGHT`、`ENTER`、`SPACE`，其余未映射按键全部吞掉。
5. **玩家槽位分配（`1P`–`4P`）**：
   - 仅真实手柄参与占槽；断开保留其余玩家槽位不重排；重连占最低空闲槽位；未分配槽位或非正设备 ID 回退到 `1P`（`player=0`）。
