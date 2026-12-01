#!/usr/bin/env python3
"""第 1 步（续）：主题 + 主界面布局

主题 GameboxRuntime：Gecko.App + windowFullscreen + 黑底无标题。
布局 gecko_app.xml：
  * BrowserToolbar  -> visibility=gone + layout_height=0dp（Java 类保留，反射不炸）
  * browser_actionbar (GeckoViewFlipper) -> 高度 0dp + gone（整条顶部 chrome 塌陷）
"""
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
STYLES = ROOT / "build" / "fennec" / "res" / "values" / "styles.xml"
LAYOUT = ROOT / "build" / "fennec" / "res" / "layout" / "gecko_app.xml"

MARK = "GameboxRuntime"

# ---------- 主题 ----------
s = STYLES.read_text(encoding="utf-8")
if 'name="%s"' % MARK in s:
    print("  skip (already done): theme")
else:
    theme = (
        '    <!-- GameBox Flash Runtime: 全屏无标题（GeckoBase 已 windowNoTitle，这里补 fullscreen） -->\n'
        '    <style name="%s" parent="@style/Gecko.App">\n'
        '        <item name="android:windowFullscreen">true</item>\n'
        '        <item name="android:windowNoTitle">true</item>\n'
        '        <item name="android:windowContentOverlay">@null</item>\n'
        '        <item name="android:windowBackground">@android:color/black</item>\n'
        '        <item name="android:windowAnimationStyle">@null</item>\n'
        '    </style>\n'
        '</resources>'
    ) % MARK
    if s.count("</resources>") != 1:
        sys.exit("FATAL: styles.xml 里 </resources> 不止一处")
    s = s.replace("</resources>", theme)
    STYLES.write_text(s, encoding="utf-8")
    print("  add style GameboxRuntime")

# ---------- 布局 ----------
lay = LAYOUT.read_text(encoding="utf-8")

TOOLBAR_OLD = ('<org.mozilla.gecko.toolbar.BrowserToolbar android:id="@id/browser_toolbar" '
               'android:background="@drawable/url_bar_bg" android:focusable="true" '
               'android:clickable="true" android:layout_width="fill_parent" '
               'android:layout_height="fill_parent" style="@style/BrowserToolbar" />')
TOOLBAR_NEW = ('<org.mozilla.gecko.toolbar.BrowserToolbar android:id="@id/browser_toolbar" '
               'android:background="@drawable/url_bar_bg" android:focusable="false" '
               'android:clickable="false" android:visibility="gone" '
               'android:layout_width="fill_parent" android:layout_height="0.0dip" '
               'style="@style/BrowserToolbar" />')

FLIPPER_OLD = ('<org.mozilla.gecko.widget.GeckoViewFlipper android:id="@id/browser_actionbar" '
               'android:focusable="true" android:clickable="true" '
               'android:layout_width="fill_parent" '
               'android:layout_height="@dimen/browser_toolbar_height_flipper">')
FLIPPER_NEW = ('<org.mozilla.gecko.widget.GeckoViewFlipper android:id="@id/browser_actionbar" '
               'android:focusable="false" android:clickable="false" '
               'android:visibility="gone" android:layout_width="fill_parent" '
               'android:layout_height="0.0dip">')

# 整条顶部 chrome（平板 tab_strip + 地址栏 flipper）一起塌陷：
# 这台电视被判成 large tablet，光藏着 BrowserToolbar 还会剩一条 tab_strip。
CHROME_OLD = ('<LinearLayout android:orientation="vertical" android:id="@id/browser_chrome" '
              'android:layout_width="fill_parent" android:layout_height="wrap_content">')
CHROME_NEW = ('<LinearLayout android:orientation="vertical" android:id="@id/browser_chrome" '
              'android:visibility="gone" android:layout_width="fill_parent" '
              'android:layout_height="0.0dip">')

# 加载进度条：默认 gone，但代码会在 navigation 时 setVisibility(VISIBLE)，高度也钉成 0dp
PROGRESS_OLD = ('<org.mozilla.gecko.toolbar.ToolbarProgressView android:id="@id/progress" '
                'android:background="@null" android:visibility="gone" '
                'android:layout_width="fill_parent" android:layout_height="14.0dip"')
PROGRESS_NEW = ('<org.mozilla.gecko.toolbar.ToolbarProgressView android:id="@id/progress" '
                'android:background="@null" android:visibility="gone" '
                'android:layout_width="fill_parent" android:layout_height="0.0dip"')

for old, new, what in ((TOOLBAR_OLD, TOOLBAR_NEW, "BrowserToolbar gone+0dp"),
                       (FLIPPER_OLD, FLIPPER_NEW, "browser_actionbar 0dp"),
                       (CHROME_OLD, CHROME_NEW, "browser_chrome 整条 gone+0dp"),
                       (PROGRESS_OLD, PROGRESS_NEW, "progress 0dp")):
    if new in lay:
        print("  skip (already done): %s" % what)
    elif lay.count(old) != 1:
        sys.exit("FATAL: %s 匹配 %d 次" % (what, lay.count(old)))
    else:
        lay = lay.replace(old, new)
        print("  %s" % what)

LAYOUT.write_text(lay, encoding="utf-8")
assert 'android:id="@id/browser_toolbar"' in lay
print("OK  layout + theme")
