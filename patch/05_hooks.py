#!/usr/bin/env python3
"""第 3 步（hook）：把 KeymapRouter 接到 Fennec 的两个点上

1) BrowserApp.onCreate / onNewIntent
       KeymapRouter.configure(getIntent())     ← 从启动 Intent 读 keymap（游戏无关）
       这两处只做「读配置」，不参与按键分发，实测无副作用。

2) GeckoView.dispatchKeyEvent  （新增 override，内容视图的第一站）
       命中 keymap -> new KeyEvent(action, dstKeyCode) -> super.dispatchKeyEvent(...)
       未命中      -> 原事件 -> super.dispatchKeyEvent(...)          （原样透传）

为什么不放在 Activity.dispatchKeyEvent：
   这台盒子（EC6108V9C / 华为 4.4）上，Fennec 走的是 AppCompat WindowCallback 链，
   在 Activity 层 override 后按键会崩在
   InputEventConsistencyVerifier.startEvent（PhoneWindow$DecorView.superDispatchKeyEvent 之后）。
   同一台机器上，普通 Activity 的同样 override 不崩（见 container/KeyProbeActivity），
   说明是 ROM 校验器 + AppCompat 组合的坑，不是我们的逻辑问题。
   GeckoView 在事件链路里面（GeckoView extends LayerView extends ScrollView），
   在这里改键既满足"分发给 LayerView"，又完全避开这条坑。
"""
import pathlib
import shutil
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
FENNEC = ROOT / "build" / "fennec"
BROWSERAPP = FENNEC / "smali" / "org" / "mozilla" / "gecko" / "BrowserApp.smali"
GECKOVIEW = FENNEC / "smali" / "org" / "mozilla" / "gecko" / "GeckoView.smali"
ROUTER_SRC = ROOT / "build" / "smali" / "com" / "gamebox" / "runtime" / "KeymapRouter.smali"
ROUTER_DST = FENNEC / "smali" / "com" / "gamebox" / "runtime" / "KeymapRouter.smali"

# ---------- 0. KeymapRouter（由 tools/java2smali.sh 从 KeymapRouter.java 生成） ----------
if not ROUTER_SRC.exists():
    sys.exit("FATAL: 缺少 %s（先跑 tools/java2smali.sh）" % ROUTER_SRC)
ROUTER_DST.parent.mkdir(parents=True, exist_ok=True)
shutil.copyfile(ROUTER_SRC, ROUTER_DST)
print("  copy smali -> %s" % ROUTER_DST.relative_to(FENNEC))

# ---------- 1. BrowserApp: 读 keymap ----------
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


src = inject_after_prologue(src, ".method public onCreate(Landroid/os/Bundle;)V",
                            CONFIGURE_ONCREATE, "BrowserApp.onCreate -> configure(getIntent())")
src = inject_after_prologue(src, ".method protected onNewIntent(Landroid/content/Intent;)V",
                            CONFIGURE_ONNEWINTENT, "BrowserApp.onNewIntent -> configure(intent)")

# 老版本的 Activity 层 dispatchKeyEvent hook 要清掉（见文件头注释）
OLD_HOOK = ".method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z"
if OLD_HOOK in src:
    i = src.index(OLD_HOOK)
    j = src.index(".end method", i) + len(".end method")
    src = src[:i] + src[j:]
    print("  remove -> BrowserApp.dispatchKeyEvent（改用 GeckoView hook）")

BROWSERAPP.write_text(src, encoding="utf-8")
print("OK  BrowserApp.smali (%d bytes)" % len(src))

# ---------- 2. GeckoView: 按键改写的唯一入口 ----------
DISPATCH = """
# GameBox runtime: 按键映射入口（内容视图第一站）。
#   命中 keymap -> KeymapRouter.remapEvent 构造 new KeyEvent(action, dstKeyCode) -> super
#   未命中      -> 原事件 -> super（与原生 Fennec 完全一致）
.method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z
    .locals 2

    invoke-static {p1}, Lcom/gamebox/runtime/KeymapRouter;->remapEvent(Landroid/view/KeyEvent;)Landroid/view/KeyEvent;
    move-result-object v0

    if-nez v0, :passthrough

    invoke-super {p0, v0}, Lorg/mozilla/gecko/gfx/LayerView;->dispatchKeyEvent(Landroid/view/KeyEvent;)Z
    move-result v1
    return v1

    :passthrough
    invoke-super {p0, p1}, Lorg/mozilla/gecko/gfx/LayerView;->dispatchKeyEvent(Landroid/view/KeyEvent;)Z
    move-result v1
    return v1
.end method
"""

gv = GECKOVIEW.read_text(encoding="utf-8")
if ".method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z" in gv:
    i = gv.index(".method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z")
    j = gv.index(".end method", i) + len(".end method")
    gv = gv[:i] + DISPATCH.strip() + gv[j:]
    print("  replace -> GeckoView.dispatchKeyEvent")
else:
    if not gv.endswith("\n"):
        gv += "\n"
    gv += DISPATCH
    print("  add -> GeckoView.dispatchKeyEvent")

assert "Lcom/gamebox/runtime/KeymapRouter;->remapEvent" in gv
GECKOVIEW.write_text(gv, encoding="utf-8")
print("OK  GeckoView.smali (%d bytes)" % len(gv))
