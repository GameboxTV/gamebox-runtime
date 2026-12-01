package com.gamebox.runtime;

import java.util.Arrays;

/**
 * Pure-Java gameplay input session: owns active mode (mouse/keys), keymap triplets,
 * session ID correlation, cursor coordinates/clamping, stick velocity curve, and
 * key/command routing decisions. Zero Android dependencies.
 */
final class InputSession {

    static final String MODE_MOUSE = "mouse";
    static final String MODE_KEYS = "keys";

    static final int DEFAULT_CURSOR_COLOR = 0xFFF5A623;
    static final int DEFAULT_WIDTH = 1280;
    static final int DEFAULT_HEIGHT = 720;

    static final int CURSOR_STEP_TAP = 12;
    static final int CURSOR_STEP_MAX = 28;
    static final long CLICK_HOLD_MS = 60L;
    static final float STICK_DEADZONE = 0.20f;
    static final float STICK_MAX_SPEED = 520.0f;

    // Android KeyEvent.KEYCODE_* constants kept numeric so InputSession stays pure Java.
    static final int KEY_HOME = 3;
    static final int KEY_BACK = 4;
    static final int KEY_DPAD_UP = 19;
    static final int KEY_DPAD_DOWN = 20;
    static final int KEY_DPAD_LEFT = 21;
    static final int KEY_DPAD_RIGHT = 22;
    static final int KEY_SPACE = 62;
    static final int KEY_ENTER = 66;
    static final int KEY_MENU = 82;
    static final int KEY_BUTTON_A = 96;
    static final int KEY_BUTTON_B = 97;
    static final int KEY_BUTTON_SELECT = 109;
    static final int KEY_BUTTON_MODE = 110;
    static final int KEY_APP_SWITCH = 187;

    enum HostAction {
        NONE,
        TOGGLE_MODE,
        KEYMAP_UPDATED,
        EXIT
    }

    static final class KeyDecision {
        enum Kind {
            SWALLOW,
            OPEN_MENU,
            TOGGLE_MODE,
            CURSOR_MOVE,
            MOUSE_CLICK,
            DISPATCH_KEY
        }

        final Kind kind;
        final int keyCode;
        final boolean virtualKeyboard;
        final boolean rightClick;
        final float cursorX;
        final float cursorY;

        private KeyDecision(Kind kind, int keyCode, boolean virtualKeyboard,
                            boolean rightClick, float cursorX, float cursorY) {
            this.kind = kind;
            this.keyCode = keyCode;
            this.virtualKeyboard = virtualKeyboard;
            this.rightClick = rightClick;
            this.cursorX = cursorX;
            this.cursorY = cursorY;
        }

        static KeyDecision swallow() {
            return new KeyDecision(Kind.SWALLOW, 0, false, false, 0f, 0f);
        }

        static KeyDecision openMenu() {
            return new KeyDecision(Kind.OPEN_MENU, 0, false, false, 0f, 0f);
        }

        static KeyDecision toggleMode() {
            return new KeyDecision(Kind.TOGGLE_MODE, 0, false, false, 0f, 0f);
        }

        static KeyDecision cursorMove(float x, float y) {
            return new KeyDecision(Kind.CURSOR_MOVE, 0, false, false, x, y);
        }

        static KeyDecision mouseClick(boolean right, float x, float y) {
            return new KeyDecision(Kind.MOUSE_CLICK, 0, false, right, x, y);
        }

        static KeyDecision dispatchKey(int keyCode, boolean virtualKeyboard) {
            return new KeyDecision(Kind.DISPATCH_KEY, keyCode, virtualKeyboard, false, 0f, 0f);
        }
    }

    private String sessionId;
    private String romUri;
    private String mode = MODE_MOUSE;
    private int[] keymap;
    private int cursorColor = DEFAULT_CURSOR_COLOR;
    private float cursorX = DEFAULT_WIDTH * 0.5f;
    private float cursorY = DEFAULT_HEIGHT * 0.5f;
    private float stickX;
    private float stickY;

    void configure(String sessionId, String romUri, String themeHex, int[] keymap,
                   int viewWidth, int viewHeight) {
        this.sessionId = sessionId;
        this.romUri = romUri;
        this.keymap = validKeymap(keymap) ? Arrays.copyOf(keymap, keymap.length) : null;
        this.mode = MODE_MOUSE;
        this.cursorColor = parseColor(themeHex, DEFAULT_CURSOR_COLOR);
        int w = effectiveWidth(viewWidth);
        int h = effectiveHeight(viewHeight);
        this.cursorX = w * 0.5f;
        this.cursorY = h * 0.5f;
        this.stickX = 0f;
        this.stickY = 0f;
    }

    String sessionId() {
        return sessionId;
    }

    String romUri() {
        return romUri;
    }

    String mode() {
        return mode;
    }

    boolean isMouseMode() {
        return MODE_MOUSE.equals(mode);
    }

    int cursorColor() {
        return cursorColor;
    }

    float cursorX() {
        return cursorX;
    }

    float cursorY() {
        return cursorY;
    }

    int[] keymapSnapshot() {
        return keymap == null ? null : Arrays.copyOf(keymap, keymap.length);
    }

    boolean hasStickVelocity() {
        return stickX != 0f || stickY != 0f;
    }

    KeyDecision handleKey(int player, int keyCode, boolean actionDown, int repeatCount,
                          int viewWidth, int viewHeight) {
        if (keyCode == KEY_BUTTON_MODE || keyCode == KEY_MENU) {
            return actionDown ? KeyDecision.openMenu() : KeyDecision.swallow();
        }
        if (keyCode == KEY_BACK || keyCode == KEY_HOME || keyCode == KEY_APP_SWITCH) {
            return KeyDecision.swallow();
        }
        if (keyCode == KEY_BUTTON_SELECT) {
            if (actionDown) {
                flipMode();
                return KeyDecision.toggleMode();
            }
            return KeyDecision.swallow();
        }

        if (isMouseMode()) {
            KeyDecision mouse = routeMouseKey(keyCode, actionDown, repeatCount, viewWidth, viewHeight);
            if (mouse != null) {
                return mouse;
            }
        }

        int mapped = remap(player, keyCode);
        if (mapped > 0) {
            return KeyDecision.dispatchKey(mapped, true);
        }
        if (isPassthrough(keyCode)) {
            return KeyDecision.dispatchKey(keyCode, false);
        }
        return KeyDecision.swallow();
    }

    boolean updateStick(boolean isGamepadOrJoystick, float x, float y, float hatX, float hatY) {
        if (!isMouseMode() || !isGamepadOrJoystick) {
            stickX = 0f;
            stickY = 0f;
            return false;
        }
        float rawX = x;
        float rawY = y;
        if (Math.abs(rawX) < STICK_DEADZONE && Math.abs(rawY) < STICK_DEADZONE) {
            rawX = hatX;
            rawY = hatY;
        }
        stickX = stickCurve(rawX);
        stickY = stickCurve(rawY);
        return hasStickVelocity();
    }

    boolean stepStick(float dtSec, int viewWidth, int viewHeight) {
        if (!isMouseMode() || !hasStickVelocity()) {
            return false;
        }
        float clampedDt = dtSec < 0f ? 0f : (dtSec > 0.1f ? 0.1f : dtSec);
        moveCursor(stickX * clampedDt, stickY * clampedDt, viewWidth, viewHeight);
        return true;
    }

    void moveCursor(float dx, float dy, int viewWidth, int viewHeight) {
        int w = effectiveWidth(viewWidth);
        int h = effectiveHeight(viewHeight);
        cursorX = clamp(cursorX + dx, 0f, w - 1f);
        cursorY = clamp(cursorY + dy, 0f, h - 1f);
    }

    HostAction applyHostCommand(String reqSession, String cmd, int[] newKeymap) {
        if (reqSession != null && sessionId != null && !reqSession.equals(sessionId)) {
            return HostAction.NONE;
        }
        if ("mode".equals(cmd)) {
            flipMode();
            return HostAction.TOGGLE_MODE;
        }
        if ("keymap".equals(cmd)) {
            if (newKeymap == null || newKeymap.length == 0) {
                keymap = null;
                return HostAction.KEYMAP_UPDATED;
            }
            if (validKeymap(newKeymap)) {
                keymap = Arrays.copyOf(newKeymap, newKeymap.length);
                return HostAction.KEYMAP_UPDATED;
            }
            return HostAction.NONE;
        }
        if ("exit".equals(cmd)) {
            return HostAction.EXIT;
        }
        return HostAction.NONE;
    }

    static int parseColor(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        String raw = hex.startsWith("#") ? hex.substring(1) : hex;
        if (raw.length() != 6 && raw.length() != 8) return fallback;
        try {
            long parsed = Long.parseLong(raw, 16);
            if (raw.length() == 6) {
                return (int) (0xFF000000L | parsed);
            }
            return (int) parsed;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private KeyDecision routeMouseKey(int keyCode, boolean actionDown, int repeatCount,
                                      int viewWidth, int viewHeight) {
        switch (keyCode) {
            case KEY_DPAD_LEFT:
            case KEY_DPAD_RIGHT:
            case KEY_DPAD_UP:
            case KEY_DPAD_DOWN:
                if (actionDown) {
                    int step = Math.min(CURSOR_STEP_MAX,
                            CURSOR_STEP_TAP + Math.max(0, repeatCount) * 2);
                    int dx = keyCode == KEY_DPAD_LEFT ? -step : (keyCode == KEY_DPAD_RIGHT ? step : 0);
                    int dy = keyCode == KEY_DPAD_UP ? -step : (keyCode == KEY_DPAD_DOWN ? step : 0);
                    moveCursor(dx, dy, viewWidth, viewHeight);
                    return KeyDecision.cursorMove(cursorX, cursorY);
                }
                return KeyDecision.swallow();
            case KEY_BUTTON_A:
            case KEY_BUTTON_B:
                return actionDown
                        ? KeyDecision.mouseClick(keyCode == KEY_BUTTON_B, cursorX, cursorY)
                        : KeyDecision.swallow();
            default:
                return null;
        }
    }

    private void flipMode() {
        mode = isMouseMode() ? MODE_KEYS : MODE_MOUSE;
        if (!isMouseMode()) {
            stickX = 0f;
            stickY = 0f;
        }
    }

    private int remap(int player, int keyCode) {
        if (keymap == null || keymap.length < 3 || keymap.length % 3 != 0) {
            return 0;
        }
        for (int i = 0; i + 2 < keymap.length; i += 3) {
            if (keymap[i] == player && keymap[i + 1] == keyCode) {
                return keymap[i + 2];
            }
        }
        return 0;
    }

    private static boolean isPassthrough(int keyCode) {
        return keyCode == KEY_DPAD_UP
                || keyCode == KEY_DPAD_DOWN
                || keyCode == KEY_DPAD_LEFT
                || keyCode == KEY_DPAD_RIGHT
                || keyCode == KEY_ENTER
                || keyCode == KEY_SPACE;
    }

    private static boolean validKeymap(int[] map) {
        return map != null && map.length >= 3 && map.length % 3 == 0;
    }

    private static float stickCurve(float v) {
        float a = Math.abs(v);
        if (a < STICK_DEADZONE) return 0f;
        float norm = (a - STICK_DEADZONE) / (1.0f - STICK_DEADZONE);
        if (norm > 1.0f) norm = 1.0f;
        return Math.copySign(norm * norm * STICK_MAX_SPEED, v);
    }

    private static int effectiveWidth(int w) {
        return w > 0 ? w : DEFAULT_WIDTH;
    }

    private static int effectiveHeight(int h) {
        return h > 0 ? h : DEFAULT_HEIGHT;
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }
}
