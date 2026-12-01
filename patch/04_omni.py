#!/usr/bin/env python3
"""第 2 步：固化 assets/omni.ja（defaults/pref/mobile.js 末尾追加 runtime 默认 pref）

做法：把原 omni.ja 的每个条目按「原顺序 + 原压缩方式 + 原时间戳」重写一遍，
只替换 defaults/pref/mobile.js 的内容（不新增重复条目，Gecko 的 zip reader 只认同一条）。
"""
import pathlib
import sys
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
OMNI = ROOT / "build" / "fennec" / "assets" / "omni.ja"
TARGET = "defaults/pref/mobile.js"
MARK = '// ---- GameBox Flash Runtime overrides ----'

BLOCK = """
// ---- GameBox Flash Runtime overrides ----
// Flash: 0=never 1=ask 2=always activate
pref("plugin.state.flash", 2);
pref("media.plugins.enabled", true);
// 不做会话恢复 / 遥测 / 自更新
pref("browser.sessionstore.resume_from_crash", false);
pref("toolkit.telemetry.enabled", false);
pref("toolkit.telemetry.unified", false);
pref("app.update.enabled", false);
pref("app.update.auto", false);
// 首启不要引导页（uidiscovery / locale picker 都不弹）
pref("browser.firstrun.show.uidiscovery", false);
pref("browser.firstrun.show.localepicker", false);
// 顶部 chrome 已拆掉，关掉动态工具栏动画（否则滚动时仍会做 toolbar 位移）
pref("browser.chrome.dynamictoolbar", false);
pref("browser.snippets.enabled", false);
"""

with zipfile.ZipFile(OMNI) as zin:
    infos = zin.infolist()
    blobs = {i.filename: zin.read(i.filename) for i in infos}

if TARGET not in blobs:
    sys.exit("FATAL: %s 不在 omni.ja 里" % TARGET)

js = blobs[TARGET].decode("utf-8")
if MARK in js:
    print("  skip (already done): %s" % TARGET)
else:
    js = js.rstrip("\n") + "\n" + BLOCK
    blobs[TARGET] = js.encode("utf-8")
    with zipfile.ZipFile(OMNI, "w") as zout:
        for info in infos:                      # 原顺序、原 compress_type、原日期
            zout.writestr(info, blobs[info.filename])
    print("  patched %s (+%d bytes)" % (TARGET, len(BLOCK)))

# 自检：仍能当 zip 打开，且 prefs 在里面
with zipfile.ZipFile(OMNI) as z:
    if z.testzip() is not None:
        sys.exit("FATAL: omni.ja 损坏")
    got = z.read(TARGET).decode("utf-8")
for needle in ('pref("plugin.state.flash", 2)', 'pref("browser.sessionstore.resume_from_crash", false)',
               'pref("toolkit.telemetry.enabled", false)', 'pref("app.update.enabled", false)',
               'pref("browser.firstrun.show.uidiscovery", false)',
               'pref("browser.firstrun.show.localepicker", false)'):
    assert needle in got, needle
print("OK  omni.ja %d bytes, %d entries" % (OMNI.stat().st_size, len(infos)))
