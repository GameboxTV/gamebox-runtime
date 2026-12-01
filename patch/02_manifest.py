#!/usr/bin/env python3
"""第 1 步：Fennec 47 隐身 / 去壳改造 —— AndroidManifest.xml

只做「容器/运行时分发」需要的最小改造，Java 类一个不删（防反射崩溃）：
  0. 全局把 org.mozilla.firefox 换成 com.gamebox.runtime.flash
     （包名 + 9 个 provider authorities + 自定义 permission 前缀 + taskAffinity/process
      + 各类自己的 action 字符串，一次换干净）
  1. 去掉 sharedUserId（否则与已装 Firefox 抢同一 shared user id，签名不同直接装不上）
  2. 删掉所有 android.intent.category.LAUNCHER（连同 MULTIWINDOW_LAUNCHER），
     电视桌面 / 应用抽屉里彻底隐身；只留 MAIN + VIEW(scheme) 供显式 Intent 拉起
  3. 主 Activity（org.mozilla.gecko.BrowserApp）锁 sensorLandscape 全屏无标题主题
  4. 删掉 Sync / Telemetry / Update / Stumbler 等后台 service + receiver
"""
import re
import sys
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
MANIFEST = ROOT / "build" / "fennec" / "AndroidManifest.xml"

NEW_PKG = "com.gamebox.runtime.flash"
OLD_PKG = "org.mozilla.firefox"


def sub1(src, old, new, what):
    n = src.count(old)
    if n != 1:
        sys.exit("FATAL: %s expect 1 occurrence, got %d (%r)" % (what, n, old[:70]))
    return src.replace(old, new)


m = MANIFEST.read_text(encoding="utf-8")

# ---------- 0. 全局换包名（幂等） ----------
m, n = re.subn(OLD_PKG, NEW_PKG, m)
if n:
    print("  %-52s x%d" % ("debrand: %s -> %s" % (OLD_PKG, NEW_PKG), n))
else:
    print("  skip (already done): debrand")

# ---------- 1. 去 sharedUserId ----------
m, n = re.subn(r'\s+android:sharedUserId="[^"]*"', "", m)
print("  %-52s %s" % ("drop sharedUserId", "x%d" % n if n else "skip (already done)"))

# package 属性一定是新包名（幂等）
if 'package="%s"' % NEW_PKG not in m:
    sys.exit("FATAL: package 属性不是 " + NEW_PKG)

# ---------- 2. 隐身：去掉所有 launcher category ----------
for cat in ("LAUNCHER", "MULTIWINDOW_LAUNCHER"):
    pat = re.compile(r'\s*<category android:name="android\.intent\.category\.%s"/>\n' % cat)
    m, n = pat.subn("\n", m)
    print("  %-52s x%d" % ("drop category." + cat, n))

# ---------- 3. 主 Activity：锁横屏 + 全屏无标题 ----------
dup = 'android:screenOrientation="sensorLandscape" '
while dup * 2 in m:                     # 幂等去重（aapt2 对重复属性是 fatal）
    m = m.replace(dup * 2, dup)
    print("  dedupe: screenOrientation")

ACT_HEAD = ('<activity android:alwaysRetainTaskState="true" android:configChanges='
            '"keyboard|keyboardHidden|layoutDirection|locale|mcc|mnc|orientation|screenSize" '
            'android:exported="true" android:label="@string/moz_app_displayname" '
            'android:launchMode="singleTask" android:name="org.mozilla.gecko.BrowserApp"')
if dup in m:
    print("  skip (already done): screenOrientation")
else:
    m = sub1(m, ACT_HEAD, ACT_HEAD + ' android:screenOrientation="sensorLandscape"',
             "main activity: screenOrientation")

if '@style/GameboxRuntime' in m:
    print("  skip (already done): fullscreen theme")
else:
    m = subn = sub1(m, 'android:theme="@style/Gecko.App"', 'android:theme="@style/GameboxRuntime"',
                    "main activity: fullscreen theme")

# ---------- 4. 砍掉 Sync / Telemetry / Update / Stumbler 后台件 ----------
DEAD_SERVICES = [
    "org.mozilla.gecko.fxa.authenticator.FxAccountAuthenticatorService",
    "org.mozilla.gecko.fxa.receivers.FxAccountDeletedService",
    "org.mozilla.gecko.fxa.sync.FxAccountProfileService",
    "org.mozilla.gecko.fxa.sync.FxAccountSyncService",
    "org.mozilla.gecko.telemetry.TelemetryUploadService",
    "org.mozilla.gecko.updater.UpdateService",
    "org.mozilla.mozstumbler.service.stumblerthread.StumblerService",
    "org.mozilla.mozstumbler.service.uploadthread.UploadAlarmReceiver$UploadAlarmService",
    "org.mozilla.gecko.tabqueue.TabReceivedService",
]
DEAD_RECEIVERS = [
    "org.mozilla.gecko.fxa.receivers.FxAccountDeletedReceiver",
    "org.mozilla.gecko.fxa.receivers.FxAccountUpgradeReceiver",
    "org.mozilla.gecko.GeckoUpdateReceiver",
    "org.mozilla.mozstumbler.service.uploadthread.UploadAlarmReceiver",
    "org.mozilla.mozstumbler.service.mainthread.PassiveServiceReceiver",
]


def drop_tag(src, tag, name):
    for pat in (
        re.compile(r'\s*<%s[^>]*android:name="%s"[^>]*?/>' % (tag, re.escape(name))),
        re.compile(r'\s*<%s[^>]*android:name="%s".*?</%s>' % (tag, re.escape(name), tag), re.S),
    ):
        src, n = pat.subn("", src)
        if n:
            print("  %-52s x%d" % ("drop <%s %s>" % (tag, name.split(".")[-1]), n))
            return src
    print("  skip (absent): <%s %s>" % (tag, name))
    return src


for s in DEAD_SERVICES:
    m = drop_tag(m, "service", s)
for r in DEAD_RECEIVERS:
    m = drop_tag(m, "receiver", r)

# ---------- 5. 注册 HostCommands receiver（收宿主模式/键位/退出命令） ----------
HOST_RECEIVER = (
    '        <receiver android:exported="true" android:name="com.gamebox.runtime.HostCommands">\n'
    '            <intent-filter>\n'
    '                <action android:name="org.local.gamebox.action.RUNTIME_COMMAND"/>\n'
    '            </intent-filter>\n'
    '        </receiver>\n'
)
if 'android:name="com.gamebox.runtime.HostCommands"' in m:
    print("  skip (already done): <receiver HostCommands>")
else:
    m = sub1(m, "    </application>", HOST_RECEIVER + "    </application>",
             "register HostCommands receiver")

# ---------- sanity ----------
assert 'package="%s"' % NEW_PKG in m
assert "sharedUserId" not in m
assert "%s.db.browser" % NEW_PKG in m and "%s.db.browser" % OLD_PKG not in m
assert "%s_fxaccount.permission.PER_ACCOUNT_TYPE" % NEW_PKG in m
assert "%s.permission.PER_ANDROID_PACKAGE" % NEW_PKG in m
assert "%s.profiles" % NEW_PKG in m
assert "android.intent.category.LAUNCHER" not in m
assert 'android:screenOrientation="sensorLandscape"' in m
assert "@style/GameboxRuntime" in m
assert "UpdateService" not in m and "TelemetryUploadService" not in m
assert "FxAccountSyncService" not in m and "StumblerService" not in m
assert 'android:name="com.gamebox.runtime.HostCommands"' in m
assert "org.local.gamebox.action.RUNTIME_COMMAND" in m

MANIFEST.write_text(m, encoding="utf-8")
print("\nOK  %s (%d bytes)" % (MANIFEST.name, len(m)))
