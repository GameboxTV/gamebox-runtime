package com.gamebox.runtime;

import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * 一局游戏的全部输入状态。**这是运行时唯一的输入 module**。
 *
 * <p>它拥有的东西（别的类一律不碰）：
 * <ul>
 *   <li>{@link #mode} —— 模式：{@code keys} 或 {@code mouse}。模式裁决的是「哪些按钮归鼠标」，
 *       不是「要不要映射」。X/Y/L1/R1 在任何模式下都走键位表；A/B 与方向键在鼠标模式下归鼠标。</li>
 *   <li>{@link #keymap} —— 键位三元组 {@code [player, 设备键, 游戏键, ...]}；空 = 只透传方向键。</li>
 *   <li>{@link #session} —— 本局标识，事件里原样带回。</li>
 * </ul>
 *
 * <p>三条不变式（对任何 SWF 都成立，不按游戏写分支）：
 * <ol>
 *   <li>单收口：所有按键都进 {@link #route(KeyEvent)}。</li>
 *   <li>白名单放行：只有方向键、以及本局键位表里出现过的设备键能出到 Gecko；其余一律吞掉。</li>
 *   <li>BACK / MENU / GUIDE 永远不出系统：GUIDE 开宿主的游戏菜单，BACK 交给宿主决定。</li>
 * </ol>
 */
public final class KeymapRouter {

    private static final String TAG = "GameboxRuntime";

    public static final String MODE_KEYS = "keys";
    public static final String MODE_MOUSE = "mouse";

    private static final KeymapRouter INSTANCE = new KeymapRouter();

    private String mode = MODE_KEYS;
    private int[] keymap;
    private String session;
    private String romPath;
    private View content;

    private KeymapRouter() {
    }

    // ------------------------------------------------------------------ 一局的开始

    /** 从启动 Intent 建立一局：模式、键位、会话。每次启动都重建，没有跨局残留。 */
    public static void configure(Intent intent) {
        KeymapRouter s = INSTANCE;
        s.keymap = null;
        s.mode = MODE_KEYS;
        if (intent == null) return;
        s.session = intent.getStringExtra("gb.session");
        if (intent.getData() != null) s.romPath = intent.getData().getPath();
        String m = intent.getStringExtra("gb.mode");
        if (MODE_MOUSE.equals(m)) s.mode = MODE_MOUSE;
        int[] map = intent.getIntArrayExtra("gb.keymap");
        if (map != null && map.length >= 3 && map.length % 3 == 0) s.keymap = map;
        Log.i(TAG, "session=" + s.session + " mode=" + s.mode
                + " gameid=" + intent.getStringExtra("gb.gameid")
                + " bindings=" + (s.keymap == null ? 0 : s.keymap.length / 3));
    }

    /** 注入点用的名字：与 {@link #route(KeyEvent)} 同一件事。 */
    public static KeyEvent remapEvent(KeyEvent ev) {
        return route(ev);
    }

    /** 内容视图登记（GeckoView attach 时），并把焦点收归内容视图。 */
    public static void attach(View v) {
        INSTANCE.content = v;
        grabFocus(v);
    }

    private static void grabFocus(final View v) {
        if (v == null) return;
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
        v.requestFocus();
        Runnable retry = new Runnable() {
            @Override public void run() {
                v.requestFocus();
            }
        };
        v.post(retry);
        v.postDelayed(retry, 1500L);
        v.postDelayed(retry, 4000L);
    }

    // ------------------------------------------------------------------ 收口

    /**
     * 唯一的按键入口。
     *
     * @return 交给 Gecko 的事件；{@code null} = 吞掉
     */
    public static KeyEvent route(KeyEvent ev) {
        if (ev == null) return null;
        final int code = ev.getKeyCode();
        final boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;

        // (1) 永不外泄的三个键
        if (code == KeyEvent.KEYCODE_BUTTON_MODE || code == KeyEvent.KEYCODE_MENU) {
            if (down) openMenu();
            return null;
        }
        if (code == KeyEvent.KEYCODE_BACK
                || code == KeyEvent.KEYCODE_HOME
                || code == KeyEvent.KEYCODE_APP_SWITCH) {
            return null;                    // 交给宿主决定（退出走菜单命令）
        }
        if (code == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (down) toggleMode();
            return null;
        }

        // (2) 鼠标模式：A/B 与方向键归鼠标，其它键照旧走键位表
        if (MODE_MOUSE.equals(INSTANCE.mode) && isMouseKey(code)) {
            if (handleMouse(ev)) return null;
        }

        // (3) 键位改写 + 白名单
        final int dst = remap(portOf(ev.getDeviceId()), code);
        if (dst > 0) {
            if (down) Log.i(TAG, "P" + (portOf(ev.getDeviceId()) + 1) + " key " + code + " -> " + dst);
            return withKey(ev, dst);
        }
        return passthrough(code, down) ? ev : null;
    }

    /** 不做映射时要放行的键：方向键 + 回车/空格这类谁都用得到的。 */
    private static boolean passthrough(int code, boolean down) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_SPACE:
                return true;
            default:
                return false;               // 其余一律吞掉，不许漏给 chrome/系统
        }
    }

    /** 用原事件的全部字段造一个新事件，只换 keyCode（scanCode/deviceId/source 都要带上）。 */
    private static KeyEvent withKey(KeyEvent ev, int keyCode) {
        return new KeyEvent(ev.getDownTime(), ev.getEventTime(), ev.getAction(), keyCode,
                ev.getRepeatCount(), ev.getMetaState(), ev.getDeviceId(), ev.getScanCode(),
                ev.getFlags(), ev.getSource());
    }

    // ------------------------------------------------------------------ 键位表

    /** 命中返回游戏键，否则 -1。 */
    private static int remap(int player, int src) {
        int[] map = INSTANCE.keymap;
        if (map == null) return -1;
        for (int i = 0; i + 2 < map.length; i += 3) {
            if (map[i] == player && map[i + 1] == src) return map[i + 2];
        }
        return -1;
    }

    /** 玩家号 = 手柄类设备按 deviceId 升序的下标（第 0 支 = 1P）。 */
    static int portOf(int deviceId) {
        try {
            int[] ids = InputDevice.getDeviceIds();
            java.util.ArrayList<Integer> pads = new java.util.ArrayList<>(ids.length);
            for (int id : ids) {
                InputDevice d = InputDevice.getDevice(id);
                if (d == null) continue;
                int src = d.getSources();
                if ((src & InputDevice.SOURCE_JOYSTICK) != 0 || (src & InputDevice.SOURCE_GAMEPAD) != 0) {
                    pads.add(id);
                }
            }
            java.util.Collections.sort(pads);
            int idx = pads.indexOf(deviceId);
            return idx < 0 ? 0 : idx;
        } catch (Throwable t) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ 鼠标层

    private static boolean isMouseKey(int code) {
        return code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BUTTON_B
                || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    /** A = 左键，B = 右键，方向键 = 移光标。 */
    private static boolean handleMouse(KeyEvent ev) {
        // 第一阶段先只吞掉，光标与点击在下一版接上（先把白名单这条链跑通）
        return true;
    }

    /** 摇杆：鼠标模式下移动光标。 */
    public static boolean onStick(MotionEvent ev) {
        return MODE_MOUSE.equals(INSTANCE.mode);
    }

    // ------------------------------------------------------------------ 模式与菜单

    private static void toggleMode() {
        INSTANCE.mode = MODE_MOUSE.equals(INSTANCE.mode) ? MODE_KEYS : MODE_MOUSE;
        Log.i(TAG, "mode -> " + INSTANCE.mode);
        notifyHost("mode", "gb.mode", INSTANCE.mode);
    }

    private static void openMenu() {
        View v = INSTANCE.content;
        if (v == null) return;
        try {
            Intent i = new Intent();
            i.setClassName("org.local.gamebox", "org.local.gamebox.FlashMenuActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            if (INSTANCE.session != null) i.putExtra("gb.session", INSTANCE.session);
            if (INSTANCE.romPath != null) i.putExtra("gb.rom", INSTANCE.romPath);
            v.getContext().startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "openMenu failed: " + t);
        }
    }

    /** 宿主命令：mode / exit（keymap 下一版再接）。 */
    static void onHostCommand(String cmd) {
        if ("mode".equals(cmd)) toggleMode();
        else if ("exit".equals(cmd)) exit();
    }

    private static void exit() {
        View v = INSTANCE.content;
        if (v == null) return;
        Context c = v.getContext();
        if (c instanceof android.app.Activity) {
            final android.app.Activity a = (android.app.Activity) c;
            a.runOnUiThread(new Runnable() {
                @Override public void run() {
                    a.finish();
                }
            });
        }
        v.postDelayed(new Runnable() {
            @Override public void run() {
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        }, 400);
    }

    private static void notifyHost(String event, String key, String value) {
        View v = INSTANCE.content;
        if (v == null) return;
        Intent i = new Intent("org.local.gamebox.action.RUNTIME_EVENT");
        i.setPackage("org.local.gamebox");
        i.putExtra("gb.schema", 1);
        if (INSTANCE.session != null) i.putExtra("gb.session", INSTANCE.session);
        i.putExtra("gb.event", event);
        if (key != null) i.putExtra(key, value);
        v.getContext().sendBroadcast(i);
    }
}
