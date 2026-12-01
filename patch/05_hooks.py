#!/usr/bin/env python3
"""第 5 步（hook）：把 com.gamebox.runtime.* 接进 Fennec

1) 拷贝 build/smali/com/gamebox/runtime/*.smali -> build/fennec/smali/com/gamebox/runtime/
   （包含 InputSession、CursorOverlay、SlotTable、GamepadPorts、HostProtocol、HostCommands 及内部类）
2) BrowserApp.onCreate / onNewIntent -> KeymapRouter.configure(intent)
3) BrowserApp.dispatchKeyEvent -> 唯一按键收口：
       KeymapRouter.route(ev) 返回 null -> 直接 return true 吞掉（绝不传 null 给 super）
       KeymapRouter.route(ev) 返回非空 -> super.dispatchKeyEvent(mapped)
4) GeckoView.onAttachedToWindow -> KeymapRouter.attach(this)
   （登记内容视图并把焦点钉在 GeckoView 上；移除多余的 GeckoView.dispatchKeyEvent）
5) LayerView.onGenericMotionEvent -> KeymapRouter.onStick(ev)
   （鼠标模式下接管手柄摇杆移动光标）
"""
import pathlib
import shutil
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
FENNEC = ROOT / "build" / "fennec"
BROWSERAPP = FENNEC / "smali" / "org" / "mozilla" / "gecko" / "BrowserApp.smali"
GECKOVIEW = FENNEC / "smali" / "org" / "mozilla" / "gecko" / "GeckoView.smali"
LAYERVIEW = FENNEC / "smali" / "org" / "mozilla" / "gecko" / "gfx" / "LayerView.smali"
RUNTIME_SRC_DIR = ROOT / "build" / "smali" / "com" / "gamebox" / "runtime"
RUNTIME_DST_DIR = FENNEC / "smali" / "com" / "gamebox" / "runtime"

# ---------- 0. 拷贝全部运行时 smali（含内部类） ----------
smali_files = sorted(RUNTIME_SRC_DIR.glob("*.smali"))
if not smali_files:
    sys.exit("FATAL: 缺少 %s/*.smali（先跑 tools/java2smali.sh）" % RUNTIME_SRC_DIR)
if RUNTIME_DST_DIR.exists():
    shutil.rmtree(RUNTIME_DST_DIR)
RUNTIME_DST_DIR.mkdir(parents=True, exist_ok=True)
for src_file in smali_files:
    dst_file = RUNTIME_DST_DIR / src_file.name
    shutil.copyfile(src_file, dst_file)
print("  copy smali (%d files) -> %s" % (len(smali_files), RUNTIME_DST_DIR.relative_to(FENNEC)))


def inject_after_prologue(src, sig, code, label):
    if code.strip() in src:
        print("  skip (already done): %s" % label)
        return src
    i = src.find(sig)
    if i < 0:
        sys.exit("FATAL: 找不到 %s" % sig)
    j = src.find(".prologue", i)
    if j < 0:
        sys.exit("FATAL: %s 没有 .prologue" % sig)
    nl = src.find("\n", j)
    src = src[:nl + 1] + code + src[nl + 1:]
    print("  inject -> %s" % label)
    return src


def remove_method(src, sig, label):
    if sig not in src:
        return src
    i = src.index(sig)
    j = src.index(".end method", i) + len(".end method")
    # Also strip trailing newline if any
    if j < len(src) and src[j] == "\n":
        j += 1
    src = src[:i] + src[j:]
    print("  remove -> %s" % label)
    return src


# ---------- 1. BrowserApp: 配置 + 唯一按键收口 ----------
src = BROWSERAPP.read_text(encoding="utf-8")

CONFIGURE_ONCREATE = (
    "\n    # GameBox runtime: 从启动 Intent 读取动态下发的 keymap（游戏无关）\n"
    "    invoke-virtual {p0}, Lorg/mozilla/gecko/BrowserApp;->getIntent()Landroid/content/Intent;\n"
    "    move-result-object v0\n"
    "    invoke-static {v0}, Lcom/gamebox/runtime/KeymapRouter;->configure(Landroid/content/Intent;)V\n"
)
CONFIGURE_ONNEWINTENT = (
    "\n    # GameBox runtime: singleTask 复用同一个 Activity，键位重新下发\n"
    "    invoke-static {p1}, Lcom/gamebox/runtime/KeymapRouter;->configure(Landroid/content/Intent;)V\n"
)

src = inject_after_prologue(src, ".method public onCreate(Landroid/os/Bundle;)V",
                            CONFIGURE_ONCREATE, "BrowserApp.onCreate -> configure(getIntent())")
src = inject_after_prologue(src, ".method protected onNewIntent(Landroid/content/Intent;)V",
                            CONFIGURE_ONNEWINTENT, "BrowserApp.onNewIntent -> configure(intent)")

DISPATCH_SIG = ".method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z"
DISPATCH_METHOD = """
# GameBox runtime: 唯一按键入口（Activity 层，不依赖子视图焦点）。
#   route(ev) == null -> 直接 return true 吞掉（绝不传 null 给 super）
#   route(ev) != null -> super.dispatchKeyEvent(mapped)
.method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z
    .locals 2

    invoke-static {p1}, Lcom/gamebox/runtime/KeymapRouter;->route(Landroid/view/KeyEvent;)Landroid/view/KeyEvent;
    move-result-object v0

    if-nez v0, :dispatch

    const/4 v1, 0x1
    return v1

    :dispatch
    invoke-super {p0, v0}, Lorg/mozilla/gecko/GeckoApp;->dispatchKeyEvent(Landroid/view/KeyEvent;)Z
    move-result v1
    return v1
.end method
"""

if DISPATCH_SIG in src:
    i = src.index(DISPATCH_SIG)
    j = src.index(".end method", i) + len(".end method")
    src = src[:i] + DISPATCH_METHOD.strip() + src[j:]
    print("  replace -> BrowserApp.dispatchKeyEvent")
else:
    if not src.endswith("\n"):
        src += "\n"
    src += DISPATCH_METHOD
    print("  add -> BrowserApp.dispatchKeyEvent")

assert "Lcom/gamebox/runtime/KeymapRouter;->configure" in src
assert "Lcom/gamebox/runtime/KeymapRouter;->route" in src
BROWSERAPP.write_text(src, encoding="utf-8")
print("OK  BrowserApp.smali (%d bytes)" % len(src))

# ---------- 2. GeckoView: 登记内容视图 + 清理重复的 dispatchKeyEvent ----------
gv = GECKOVIEW.read_text(encoding="utf-8")

ATTACH_HOOK = (
    "\n    # GameBox runtime: 登记内容视图并把焦点钉在 GeckoView\n"
    "    invoke-static {p0}, Lcom/gamebox/runtime/KeymapRouter;->attach(Landroid/view/View;)V\n"
)
gv = inject_after_prologue(gv, ".method public onAttachedToWindow()V",
                           ATTACH_HOOK, "GeckoView.onAttachedToWindow -> attach(this)")
gv = remove_method(gv, ".method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z",
                   "GeckoView.dispatchKeyEvent（收口已统一至 BrowserApp）")

assert "Lcom/gamebox/runtime/KeymapRouter;->attach" in gv
GECKOVIEW.write_text(gv, encoding="utf-8")
print("OK  GeckoView.smali (%d bytes)" % len(gv))

# ---------- 3. LayerView: 鼠标模式摇杆控制光标 ----------
lv = LAYERVIEW.read_text(encoding="utf-8")
STICK_HOOK = (
    "\n    # GameBox runtime: 鼠标模式下接管摇杆移动光标\n"
    "    invoke-static {p1}, Lcom/gamebox/runtime/KeymapRouter;->onStick(Landroid/view/MotionEvent;)Z\n"
    "    move-result v0\n"
    "    if-eqz v0, :gb_stick_pass\n"
    "    const/4 v0, 0x1\n"
    "    return v0\n"
    "    :gb_stick_pass\n"
)
lv = inject_after_prologue(lv, ".method public onGenericMotionEvent(Landroid/view/MotionEvent;)Z",
                           STICK_HOOK, "LayerView.onGenericMotionEvent -> onStick(ev)")
assert "Lcom/gamebox/runtime/KeymapRouter;->onStick" in lv
LAYERVIEW.write_text(lv, encoding="utf-8")
print("OK  LayerView.smali (%d bytes)" % len(lv))
