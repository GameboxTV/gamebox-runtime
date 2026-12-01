package com.gamebox.runtime;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.PopupWindow;

import java.util.ArrayList;
import java.util.Collections;

/**
 * 一局游戏的全部输入状态。**这是运行时唯一的输入 module**。
 *
 * <p>它拥有的东西（别的类一律不碰）：
 * <ul>
 *   <li>{@link #mode} —— 模式：{@code keys} 或 {@code mouse}。模式裁决的是「哪些按钮归鼠标」，
 *       不是「要不要映射」。X/Y/L1/R1 在任何模式下都走键位表；A/B 与方向键在鼠标模式下归鼠标。</li>
 *   <li>{@link #keymap} —— 键位三元组 {@code [player, 设备键, 游戏键, ...]}；空 = 只透传白名单。</li>
 *   <li>{@link #cursorColor} —— 光标填充色，来自宿主 {@code gb.theme}（联动当前主题）。</li>
 *   <li>{@link #session} —— 本局标识，事件与命令据此匹配当前会话。</li>
 * </ul>
 *
 * <p>三条不变式（对任何 SWF 都成立，不按游戏写分支）：
 * <ol>
 *   <li>单收口：所有按键都进 {@link #route(KeyEvent)}。</li>
 *   <li>白名单放行：只有方向键、回车/空格、以及本局键位表里出现过的设备键能出到 Gecko；其余一律吞掉。</li>
 *   <li>BACK / MENU / GUIDE 永远不出系统：GUIDE/MENU 开宿主游戏菜单，BACK 交给宿主决定。</li>
 * </ol>
 */
public final class KeymapRouter {

    private static final String TAG = "GameboxRuntime";

    public static final String MODE_KEYS = "keys";
    public static final String MODE_MOUSE = "mouse";

    private static final int DEFAULT_CURSOR_COLOR = 0xFFF5A623; // 对齐 GameBox 默认 amber 主题
    private static final int CURSOR_STROKE_COLOR = 0xCC202020;
    private static final int CURSOR_STEP_TAP = 12;
    private static final int CURSOR_STEP_MAX = 28;
    private static final long CLICK_HOLD_MS = 60L;
    private static final float STICK_DEADZONE = 0.20f;
    private static final float STICK_MAX_SPEED = 520.0f;

    private static final KeymapRouter INSTANCE = new KeymapRouter();

    private String mode = MODE_MOUSE;
    private int[] keymap;
    private String session;
    private String romPath;
    private View content;

    private int cursorColor = DEFAULT_CURSOR_COLOR;
    private float cursorX = 640.0f;
    private float cursorY = 360.0f;
    private PopupWindow cursorWindow;
    private View cursorView;

    private volatile float axisX;
    private volatile float axisY;
    private float velX;
    private float velY;
    private long lastFrameNs;
    private boolean animating;

    private final Runnable stickFrame = new Runnable() {
        @Override public void run() {
            View v = content;
            if (v == null || !MODE_MOUSE.equals(mode)) {
                animating = false;
                lastFrameNs = 0L;
                return;
            }
            long now = System.nanoTime();
            float dt = lastFrameNs == 0L ? (1.0f / 60.0f) : Math.min(0.05f, (now - lastFrameNs) / 1e9f);
            lastFrameNs = now;

            float vx = stickCurve(axisX) * STICK_MAX_SPEED;
            float vy = stickCurve(axisY) * STICK_MAX_SPEED;
            boolean active = vx != 0.0f || vy != 0.0f;
            velX = vx;
            velY = vy;

            int dx = Math.round(vx * dt);
            int dy = Math.round(vy * dt);
            if (dx != 0 || dy != 0) moveCursor(dx, dy);

            if (active) {
                v.postOnAnimation(this);
            } else {
                animating = false;
                lastFrameNs = 0L;
            }
        }
    };

    private KeymapRouter() {
    }

    // ------------------------------------------------------------------ 一局的开始

    /** 从启动 Intent 建立一局：默认鼠标模式，载入键位、主题色、会话。每次启动都重建，没有跨局残留。 */
    public static void configure(Intent intent) {
        KeymapRouter s = INSTANCE;
        s.keymap = null;
        s.mode = MODE_MOUSE;
        s.cursorColor = DEFAULT_CURSOR_COLOR;
        s.cursorX = 640.0f;
        s.cursorY = 360.0f;
        s.axisX = 0.0f;
        s.axisY = 0.0f;
        s.velX = 0.0f;
        s.velY = 0.0f;
        s.animating = false;
        if (intent == null) return;

        s.session = intent.getStringExtra("gb.session");
        if (intent.getData() != null) s.romPath = intent.getData().getPath();
        s.cursorColor = parseColor(intent.getStringExtra("gb.theme"), DEFAULT_CURSOR_COLOR);
        int[] map = intent.getIntArrayExtra("gb.keymap");
        if (map != null && map.length >= 3 && map.length % 3 == 0) s.keymap = map;

        if (s.content != null) {
            showCursor(false);
            if (MODE_MOUSE.equals(s.mode)) showCursor(true);
        }
        Log.i(TAG, String.format("session=%s mode=%s theme=#%06X gameid=%s bindings=%d",
                s.session, s.mode, 0xFFFFFF & s.cursorColor,
                intent.getStringExtra("gb.gameid"),
                s.keymap == null ? 0 : s.keymap.length / 3));
    }

    /** 注入点用的名字：与 {@link #route(KeyEvent)} 同一件事。 */
    public static KeyEvent remapEvent(KeyEvent ev) {
        return route(ev);
    }

    /** 内容视图登记（GeckoView attach 时），把焦点收归内容视图并按当前模式同步光标。 */
    public static void attach(final View v) {
        INSTANCE.content = v;
        grabFocus(v);
        if (v != null && MODE_MOUSE.equals(INSTANCE.mode)) {
            v.post(new Runnable() {
                @Override public void run() {
                    if (MODE_MOUSE.equals(INSTANCE.mode)) showCursor(true);
                }
            });
        }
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

        // (1) 永不外泄的控制键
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

        // (2) 鼠标模式：A/B 与方向键归鼠标，其它键（含 X/Y/L1/R1）照旧走键位表
        if (MODE_MOUSE.equals(INSTANCE.mode) && isMouseKey(code)) {
            if (handleMouse(ev)) return null;
        }

        // (3) 键位改写 + 白名单
        final int player = portOf(ev.getDeviceId());
        final int dst = remap(player, code);
        if (dst > 0) {
            if (down) Log.i(TAG, "P" + (player + 1) + " key " + code + " -> " + dst);
            return withKey(ev, dst);
        }
        return passthrough(code) ? ev : null;
    }

    /** 不做映射时要放行的键：方向键 + 回车/空格这类谁都用得到的。 */
    private static boolean passthrough(int code) {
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

    /** 构造标准虚拟键盘事件（保留时间戳与修饰键，确保字符映射可用且不被手柄逻辑二次拦截）。 */
    private static KeyEvent withKey(KeyEvent ev, int keyCode) {
        return new KeyEvent(ev.getDownTime(), ev.getEventTime(), ev.getAction(), keyCode,
                ev.getRepeatCount(), ev.getMetaState(),
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                ev.getFlags(), InputDevice.SOURCE_KEYBOARD);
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

    /** 玩家号 = 真实手柄设备按 deviceId 升序的下标（第 0 支 = 1P），排除键盘型遥控器。 */
    static int portOf(int deviceId) {
        try {
            int[] ids = InputDevice.getDeviceIds();
            ArrayList<Integer> pads = new ArrayList<>(ids.length);
            for (int id : ids) {
                InputDevice d = InputDevice.getDevice(id);
                if (d == null) continue;
                int src = d.getSources();
                boolean hasStick = (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
                boolean isPad = (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                        && d.getKeyboardType() != InputDevice.KEYBOARD_TYPE_ALPHABETIC;
                if (hasStick || isPad) {
                    pads.add(id);
                }
            }
            Collections.sort(pads);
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

    /** A = 左键，B = 右键，方向键 = 移光标（点按精细，长按温和加速）。 */
    private static boolean handleMouse(KeyEvent ev) {
        final int code = ev.getKeyCode();
        final boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
        final int step = Math.min(CURSOR_STEP_MAX, CURSOR_STEP_TAP + ev.getRepeatCount() * 2);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down) moveCursor(-step, 0);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) moveCursor(step, 0);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (down) moveCursor(0, -step);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) moveCursor(0, step);
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
                if (down) click(false);
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
                if (down) click(true);
                return true;
            default:
                return false;
        }
    }

    /** 摇杆（LayerView.onGenericMotionEvent）：仅鼠标模式拦截手柄摇杆/苦力帽。 */
    public static boolean onStick(MotionEvent ev) {
        if (ev == null || !MODE_MOUSE.equals(INSTANCE.mode)) return false;
        int src = ev.getSource();
        if ((src & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                && (src & InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD) {
            return false; // 放行 SOURCE_MOUSE 等自身合成的悬停事件
        }
        float x = ev.getAxisValue(MotionEvent.AXIS_X);
        float y = ev.getAxisValue(MotionEvent.AXIS_Y);
        if (Math.abs(x) < STICK_DEADZONE && Math.abs(y) < STICK_DEADZONE) {
            x = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
            y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
        }
        if (Math.abs(x) < STICK_DEADZONE && Math.abs(y) < STICK_DEADZONE) {
            INSTANCE.axisX = 0.0f;
            INSTANCE.axisY = 0.0f;
            return false;
        }
        INSTANCE.axisX = x;
        INSTANCE.axisY = y;
        INSTANCE.velX = 0.0f;
        INSTANCE.velY = 0.0f;
        startCursorLoop();
        return true;
    }

    private static float stickCurve(float raw) {
        float abs = Math.abs(raw);
        if (abs < STICK_DEADZONE) return 0.0f;
        float norm = (abs - STICK_DEADZONE) / (1.0f - STICK_DEADZONE);
        return (raw < 0.0f ? -1.0f : 1.0f) * norm * norm;
    }

    private static void startCursorLoop() {
        View v = INSTANCE.content;
        if (v == null || INSTANCE.animating) return;
        INSTANCE.animating = true;
        INSTANCE.lastFrameNs = 0L;
        v.postOnAnimation(INSTANCE.stickFrame);
    }

    private static void moveCursor(int dx, int dy) {
        KeymapRouter s = INSTANCE;
        View v = s.content;
        if (v == null) return;
        if (s.cursorWindow == null) showCursor(true);
        int w = v.getWidth() > 0 ? v.getWidth() : 1280;
        int h = v.getHeight() > 0 ? v.getHeight() : 720;
        s.cursorX = Math.max(0.0f, Math.min(w - 1, s.cursorX + dx));
        s.cursorY = Math.max(0.0f, Math.min(h - 1, s.cursorY + dy));
        if (s.cursorWindow != null) {
            s.cursorWindow.update((int) s.cursorX, (int) s.cursorY, -1, -1);
        }
        long now = SystemClock.uptimeMillis();
        MotionEvent hover = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE,
                s.cursorX, s.cursorY, 0);
        hover.setSource(InputDevice.SOURCE_MOUSE);
        v.dispatchGenericMotionEvent(hover);
        hover.recycle();
    }

    private static void click(boolean right) {
        final View v = INSTANCE.content;
        if (v == null) return;
        int btn = right ? MotionEvent.BUTTON_SECONDARY : MotionEvent.BUTTON_PRIMARY;
        int meta = right ? 1 : 0;
        dispatchMouseTouch(v, MotionEvent.ACTION_DOWN, btn, meta);
        Log.i(TAG, "click " + (right ? "right" : "left") + " @ "
                + (int) INSTANCE.cursorX + "," + (int) INSTANCE.cursorY);
        v.postDelayed(new Runnable() {
            @Override public void run() {
                dispatchMouseTouch(v, MotionEvent.ACTION_UP, 0, 0);
            }
        }, CLICK_HOLD_MS);
    }

    private static void dispatchMouseTouch(View v, int action, int buttonState, int metaState) {
        MotionEvent.PointerProperties props = new MotionEvent.PointerProperties();
        props.id = 0;
        props.toolType = MotionEvent.TOOL_TYPE_MOUSE;

        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = INSTANCE.cursorX;
        coords.y = INSTANCE.cursorY;
        coords.pressure = 1.0f;
        coords.size = 1.0f;

        long now = SystemClock.uptimeMillis();
        MotionEvent ev = MotionEvent.obtain(now, now, action, 1,
                new MotionEvent.PointerProperties[]{props},
                new MotionEvent.PointerCoords[]{coords},
                metaState, buttonState, 1.0f, 1.0f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        v.dispatchTouchEvent(ev);
        ev.recycle();
    }

    private static void showCursor(boolean show) {
        KeymapRouter s = INSTANCE;
        if (!show) {
            if (s.cursorWindow != null) {
                try {
                    s.cursorWindow.dismiss();
                } catch (Throwable ignored) {
                }
                s.cursorWindow = null;
                s.cursorView = null;
            }
            return;
        }
        View v = s.content;
        if (v == null) return;
        if (s.cursorWindow == null) {
            float d = v.getResources().getDisplayMetrics().density;
            CursorArrow arrow = new CursorArrow(v.getContext(), s.cursorColor, d);
            PopupWindow win = new PopupWindow(arrow, Math.round(20.0f * d), Math.round(28.0f * d));
            win.setTouchable(false);
            win.setFocusable(false);
            win.setClippingEnabled(false);
            win.setBackgroundDrawable(new ColorDrawable(0));
            win.setAnimationStyle(0);
            try {
                win.showAtLocation(v.getRootView(), 0, (int) s.cursorX, (int) s.cursorY);
                s.cursorWindow = win;
                s.cursorView = arrow;
            } catch (Throwable t) {
                Log.w(TAG, "showCursor failed: " + t);
                return;
            }
        }
        s.cursorWindow.update((int) s.cursorX, (int) s.cursorY, -1, -1);
    }

    private static int parseColor(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try {
            String raw = hex.startsWith("#") ? hex.substring(1) : hex;
            return 0xFF000000 | Integer.parseInt(raw, 16);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static final class CursorArrow extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        CursorArrow(Context ctx, int color, float density) {
            super(ctx);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(color);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1.0f, 1.6f * density));
            stroke.setColor(CURSOR_STROKE_COLOR);

            float[][] pts = {
                {0.0f, 0.0f}, {0.0f, 20.0f}, {4.6f, 15.4f},
                {7.6f, 22.0f}, {10.6f, 20.6f}, {7.6f, 14.0f}, {13.4f, 14.0f}
            };
            path.moveTo(pts[0][0] * density, pts[0][1] * density);
            for (int i = 1; i < pts.length; i++) {
                path.lineTo(pts[i][0] * density, pts[i][1] * density);
            }
            path.close();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawPath(path, fill);
            canvas.drawPath(path, stroke);
        }
    }

    // ------------------------------------------------------------------ 模式与菜单

    private static void toggleMode() {
        INSTANCE.mode = MODE_MOUSE.equals(INSTANCE.mode) ? MODE_KEYS : MODE_MOUSE;
        Log.i(TAG, "mode -> " + INSTANCE.mode);
        notifyHost("mode", "gb.mode", INSTANCE.mode);
        showCursor(MODE_MOUSE.equals(INSTANCE.mode));
        if (INSTANCE.content != null) grabFocus(INSTANCE.content);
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

    /** 宿主命令：mode / keymap / exit。 */
    static void onHostCommand(Intent intent) {
        if (intent == null) return;
        String reqSession = intent.getStringExtra("gb.session");
        if (reqSession != null && INSTANCE.session != null && !reqSession.equals(INSTANCE.session)) {
            Log.w(TAG, "ignore stale host cmd for session=" + reqSession);
            return;
        }
        String cmd = intent.getStringExtra("gb.cmd");
        if ("mode".equals(cmd)) {
            toggleMode();
        } else if ("keymap".equals(cmd)) {
            int[] map = intent.getIntArrayExtra("gb.keymap");
            if (map == null) return;
            if (map.length == 0) {
                INSTANCE.keymap = null;
                Log.i(TAG, "keymap cleared from host");
            } else if (map.length % 3 == 0) {
                INSTANCE.keymap = map;
                Log.i(TAG, "keymap updated from host: " + (map.length / 3) + " bindings");
            }
        } else if ("exit".equals(cmd)) {
            exit();
        }
    }

    private static void exit() {
        showCursor(false);
        View v = INSTANCE.content;
        if (v == null) return;
        Context c = v.getContext();
        if (c instanceof Activity) {
            final Activity a = (Activity) c;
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
        }, 400L);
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
