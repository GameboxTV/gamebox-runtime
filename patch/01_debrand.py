#!/usr/bin/env python3
"""第 1 步 (0)：全局去品牌 / 换包名（smali 里的字符串常量）

为什么必须做：只改 AndroidManifest 的 authorities 不够——
Java 侧 `BrowserContract.AUTHORITY` 等常量还写着 `org.mozilla.firefox.db.browser`，
运行时 ContentResolver 会去解析**已安装的 Firefox** 的 provider，直接
`SecurityException: Permission Denial: opening provider ... not exported from uid xxxx` 崩掉（实测）。

做法：所有 smali 文件里的字符串常量 "org.mozilla.firefox" -> "com.gamebox.runtime.flash"。
（类描述符是 `Lorg/mozilla/gecko/...` 那种斜杠形式，不会被误伤。）
omni.ja 里的同类字符串由 patch_omni.py 在同一趟 zip 重写里换掉。
"""
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SMALI = ROOT / "build" / "fennec" / "smali"
OLD = "org.mozilla.firefox"
NEW = "com.gamebox.runtime.flash"

files = total = 0
for p in SMALI.rglob("*.smali"):
    s = p.read_text(encoding="utf-8", errors="surrogateescape")
    if OLD not in s:
        continue
    n = s.count(OLD)
    total += n
    files += 1
    p.write_text(s.replace(OLD, NEW), encoding="utf-8", errors="surrogateescape")

print("  debrand smali: %d occurrences in %d files" % (total, files))

# 自检：app 自身包名字符串必须已经换掉；别人的域名/URL 不该被改名误伤
app_const = (ROOT / "build" / "fennec" / "smali" / "org" / "mozilla" / "gecko" / "AppConstants.smali")
s = app_const.read_text(encoding="utf-8")
assert 'ANDROID_PACKAGE_NAME:Ljava/lang/String; = "%s"' % NEW in s
left = sum(p.read_text(encoding="utf-8", errors="surrogateescape").count(OLD)
           for p in SMALI.rglob("*.smali"))
if left:
    sys.exit("FATAL: 仍有 %d 处 %s 未替换" % (left, OLD))
print("OK  smali debrand done")
