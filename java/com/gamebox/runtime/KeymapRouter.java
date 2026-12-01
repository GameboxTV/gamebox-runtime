package com.gamebox.runtime;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.lang.ref.WeakReference;

/**
 * Thin Android/Fennec lifecycle and input adapter invoked from smali hooks in
 * BrowserApp, GeckoView, LayerView, and HostCommands. Delegates session state
 * and routing rules to {@link InputSession}, slot tracking to {@link GamepadPorts},
 * IPC serialization to {@link HostProtocol}, and pointer rendering to {@link CursorOverlay}.
 */
public final class KeymapRouter {

    private static final String TAG = "GameboxRuntime";
    private static final KeymapRouter INSTANCE = new KeymapRouter();

    private final InputSession session = new InputSession();
    private final CursorOverlay cursor = new CursorOverlay();
    private final GamepadPorts ports = new GamepadPorts();
    private WeakReference<View> contentRef;
    private boolean stickLoopRunning;
    private long lastStickNanos;

    private final Runnable stickFrame = new Runnable() {
        @Override
        public void run() {
            View v = contentView();
            if (v == null || !session.isMouseMode() || !session.hasStickVelocity()) {
                stickLoopRunning = false;
                return;
            }
            long now = System.nanoTime();
            float dt = lastStickNanos == 0L ? (1.0f / 60.0f) : ((now - lastStickNanos) / 1.0e9f);
            lastStickNanos = now;
            if (session.stepStick(dt, v.getWidth(), v.getHeight())) {
                dispatchCursorHover(v, session.cursorX(), session.cursorY());
                cursor.show(v, session.cursorColor(), session.cursorX(), session.cursorY());
            }
            v.postOnAnimation(this);
        }
    };

    private KeymapRouter() {}

    public static void configure(Intent intent) {
        if (intent == null) return;
        HostProtocol.LaunchSpec spec = HostProtocol.parseLaunchIntent(intent);
        View v = INSTANCE.contentView();
        int w = v != null ? v.getWidth() : 0;
        int h = v != null ? v.getHeight() : 0;
        INSTANCE.session.configure(spec.session, spec.rom, spec.themeHex, spec.keymap, w, h);
        INSTANCE.stickLoopRunning = false;
        INSTANCE.cursor.hide();
        Log.i(TAG, "configure session=" + spec.session
                + " mode=" + INSTANCE.session.mode()
                + " keymap=" + (spec.keymap == null ? 0 : spec.keymap.length));
        if (v != null) {
            grabFocus(v);
            if (INSTANCE.session.isMouseMode()) {
                INSTANCE.cursor.show(v, INSTANCE.session.cursorColor(),
                        INSTANCE.session.cursorX(), INSTANCE.session.cursorY());
            }
        }
    }

    public static void attach(final View view) {
        if (view == null) return;
        INSTANCE.contentRef = new WeakReference<View>(view);
        INSTANCE.ports.attach(view.getContext(), new GamepadPorts.Listener() {
            @Override
            public void onPortChanged(int player, boolean connected) {
                Context ctx = view.getContext();
                if (ctx != null) {
                    ctx.sendBroadcast(HostProtocol.buildPadEventIntent(
                            INSTANCE.session.sessionId(), player, connected));
                }
            }
        });
        view.post(new Runnable() {
            @Override
            public void run() {
                if (INSTANCE.contentView() != view) return;
                grabFocus(view);
                if (INSTANCE.session.isMouseMode()) {
                    INSTANCE.cursor.show(view, INSTANCE.session.cursorColor(),
                            INSTANCE.session.cursorX(), INSTANCE.session.cursorY());
                }
            }
        });
    }

    public static KeyEvent route(KeyEvent ev) {
        if (ev == null) return null;
        View v = INSTANCE.contentView();
        int w = v != null ? v.getWidth() : 0;
        int h = v != null ? v.getHeight() : 0;
        int player = Math.max(0, INSTANCE.ports.portOf(ev.getDeviceId()) - 1);
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;

        InputSession.KeyDecision decision = INSTANCE.session.handleKey(
                player, ev.getKeyCode(), down, ev.getRepeatCount(), w, h);
        switch (decision.kind) {
            case OPEN_MENU:
                openMenu();
                return null;
            case TOGGLE_MODE:
                onModeChanged();
                return null;
            case CURSOR_MOVE:
                if (v != null) {
                    dispatchCursorHover(v, decision.cursorX, decision.cursorY);
                    INSTANCE.cursor.show(v, INSTANCE.session.cursorColor(),
                            decision.cursorX, decision.cursorY);
                }
                return null;
            case MOUSE_CLICK:
                click(decision.rightClick);
                return null;
            case DISPATCH_KEY:
                return decision.virtualKeyboard ? buildMappedKeyEvent(ev, decision.keyCode) : ev;
            case SWALLOW:
            default:
                return null;
        }
    }

    public static boolean onStick(MotionEvent ev) {
        if (ev == null) return false;
        int src = ev.getSource();
        boolean padSrc = (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                || (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD;
        boolean moving = INSTANCE.session.updateStick(
                padSrc,
                ev.getAxisValue(MotionEvent.AXIS_X),
                ev.getAxisValue(MotionEvent.AXIS_Y),
                ev.getAxisValue(MotionEvent.AXIS_HAT_X),
                ev.getAxisValue(MotionEvent.AXIS_HAT_Y));
        if (!moving) {
            return false;
        }
        startCursorLoop();
        return true;
    }

    public static void onHostCommand(Intent intent) {
        HostProtocol.CommandSpec spec = HostProtocol.parseCommandIntent(intent);
        InputSession.HostAction action = INSTANCE.session.applyHostCommand(
                spec.session, spec.cmd, spec.keymap);
        switch (action) {
            case TOGGLE_MODE:
                onModeChanged();
                break;
            case KEYMAP_UPDATED:
                int[] km = INSTANCE.session.keymapSnapshot();
                Log.i(TAG, "host keymap updated len=" + (km == null ? 0 : km.length));
                break;
            case EXIT:
                exit();
                break;
            case NONE:
            default:
                break;
        }
    }

    private View contentView() {
        return contentRef == null ? null : contentRef.get();
    }

    private static void grabFocus(View v) {
        if (v == null) return;
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
        v.requestFocus();
    }

    private static void startCursorLoop() {
        View v = INSTANCE.contentView();
        if (v == null || INSTANCE.stickLoopRunning) return;
        INSTANCE.stickLoopRunning = true;
        INSTANCE.lastStickNanos = 0L;
        v.postOnAnimation(INSTANCE.stickFrame);
    }

    private static void onModeChanged() {
        String mode = INSTANCE.session.mode();
        Log.i(TAG, "mode -> " + mode);
        View v = INSTANCE.contentView();
        if (INSTANCE.session.isMouseMode()) {
            if (v != null) {
                INSTANCE.cursor.show(v, INSTANCE.session.cursorColor(),
                        INSTANCE.session.cursorX(), INSTANCE.session.cursorY());
            }
        } else {
            INSTANCE.stickLoopRunning = false;
            INSTANCE.cursor.hide();
        }
        if (v != null) {
            grabFocus(v);
            Context ctx = v.getContext();
            if (ctx != null) {
                ctx.sendBroadcast(HostProtocol.buildModeEventIntent(
                        INSTANCE.session.sessionId(), mode));
            }
        }
    }

    private static void openMenu() {
        View v = INSTANCE.contentView();
        if (v == null) return;
        Context ctx = v.getContext();
        if (ctx == null) return;
        try {
            ctx.startActivity(HostProtocol.buildMenuIntent(
                    INSTANCE.session.sessionId(), INSTANCE.session.romUri()));
        } catch (Throwable t) {
            Log.w(TAG, "openMenu failed: " + t);
        }
    }

    private static void exit() {
        Log.i(TAG, "host exit");
        INSTANCE.stickLoopRunning = false;
        INSTANCE.ports.detach();
        INSTANCE.cursor.hide();
        View v = INSTANCE.contentView();
        if (v != null) {
            Context ctx = v.getContext();
            if (ctx instanceof Activity) {
                ((Activity) ctx).finish();
            }
            v.postDelayed(new Runnable() {
                @Override
                public void run() {
                    Process.killProcess(Process.myPid());
                }
            }, 400L);
        } else {
            Process.killProcess(Process.myPid());
        }
    }

    private static KeyEvent buildMappedKeyEvent(KeyEvent src, int dstKeyCode) {
        return new KeyEvent(
                src.getDownTime(),
                src.getEventTime(),
                src.getAction(),
                dstKeyCode,
                src.getRepeatCount(),
                src.getMetaState(),
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                src.getFlags(),
                InputDevice.SOURCE_KEYBOARD);
    }

    private static void dispatchCursorHover(View v, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent hover = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, x, y, 0);
        hover.setSource(InputDevice.SOURCE_MOUSE);
        v.dispatchGenericMotionEvent(hover);
        hover.recycle();
    }

    private static void click(boolean right) {
        final View v = INSTANCE.contentView();
        if (v == null) return;
        final float x = INSTANCE.session.cursorX();
        final float y = INSTANCE.session.cursorY();
        int btn = right ? MotionEvent.BUTTON_SECONDARY : MotionEvent.BUTTON_PRIMARY;
        int meta = right ? 1 : 0;
        dispatchMouseTouch(v, MotionEvent.ACTION_DOWN, btn, meta, x, y);
        Log.i(TAG, "click " + (right ? "right" : "left") + " @ " + (int) x + "," + (int) y);
        v.postDelayed(new Runnable() {
            @Override
            public void run() {
                dispatchMouseTouch(v, MotionEvent.ACTION_UP, 0, 0, x, y);
            }
        }, InputSession.CLICK_HOLD_MS);
    }

    private static void dispatchMouseTouch(View v, int action, int buttonState,
                                           int metaState, float x, float y) {
        MotionEvent.PointerProperties props = new MotionEvent.PointerProperties();
        props.id = 0;
        props.toolType = MotionEvent.TOOL_TYPE_MOUSE;

        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = x;
        coords.y = y;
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
}
