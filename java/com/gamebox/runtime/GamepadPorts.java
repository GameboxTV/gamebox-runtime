package com.gamebox.runtime;

import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.InputDevice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/**
 * 统一的手柄热插拔与玩家槽位管理（与宿主 {@code org.local.gamebox.GamepadPorts} 同构）。
 *
 * <p>规则：
 * <ul>
 *   <li>只把真实手柄（摇杆 / 非字母键盘型手柄）放进槽位，遥控器、键盘与虚拟设备不占坑、默认归 1P；</li>
 *   <li>启动时按当前已连接手柄的 deviceId 升序排入 1P、2P…；</li>
 *   <li>拔出时立刻释放对应槽位；新插入时填入编号最小的空位（例如 1P 拔掉重插仍回 1P，2P 不被顶乱；
 *       全部拔掉再依次插入则严格按插入顺序成为 1P、2P）。</li>
 * </ul>
 */
final class GamepadPorts implements InputManager.InputDeviceListener {

    interface Listener {
        void onConnected(int player, int deviceId, String name);
        void onDisconnected(int player, int deviceId);
    }

    private static final String TAG = "GameboxRuntime";
    private static final int MAX_PLAYERS = 4;

    private final int[] slots = new int[MAX_PLAYERS];
    private InputManager inputManager;
    private Listener listener;
    private boolean registered;

    GamepadPorts() {
        Arrays.fill(slots, -1);
    }

    synchronized void attach(Context ctx, Listener l) {
        this.listener = l;
        if (ctx == null) return;
        if (!registered) {
            inputManager = (InputManager) ctx.getApplicationContext()
                    .getSystemService(Context.INPUT_SERVICE);
            syncInitial();
            if (inputManager != null) {
                inputManager.registerInputDeviceListener(this, new Handler(Looper.getMainLooper()));
                registered = true;
            }
        } else {
            pruneDead();
        }
    }

    synchronized void detach() {
        if (registered && inputManager != null) {
            try {
                inputManager.unregisterInputDeviceListener(this);
            } catch (Throwable ignored) {
            }
        }
        registered = false;
        listener = null;
    }

    /** 查询 deviceId 对应的玩家下标（0=1P, 1=2P...）。非手柄设备归 1P 且不占槽位。 */
    synchronized int portOf(int deviceId) {
        int existing = slotOf(deviceId);
        if (existing >= 0) return existing;
        if (deviceId <= 0) return 0;

        InputDevice d = InputDevice.getDevice(deviceId);
        if (!isGamepad(d)) return 0;

        pruneDead();
        int slot = assignLowestFree(deviceId);
        if (slot >= 0) {
            Log.i(TAG, "gamepad bound: P" + (slot + 1) + " id=" + deviceId + " name=" + d.getName());
            if (listener != null) listener.onConnected(slot, deviceId, d.getName());
            return slot;
        }
        return 0;
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {
        final Listener cb;
        final int slot;
        final String name;
        synchronized (this) {
            InputDevice d = InputDevice.getDevice(deviceId);
            if (!isGamepad(d)) return;
            if (slotOf(deviceId) >= 0) return;
            pruneDead();
            slot = assignLowestFree(deviceId);
            if (slot < 0) return;
            name = d.getName();
            cb = listener;
            Log.i(TAG, "gamepad added: P" + (slot + 1) + " id=" + deviceId + " name=" + name);
        }
        if (cb != null) cb.onConnected(slot, deviceId, name);
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        final Listener cb;
        final int slot;
        synchronized (this) {
            slot = slotOf(deviceId);
            if (slot < 0) return;
            slots[slot] = -1;
            cb = listener;
            Log.i(TAG, "gamepad removed: P" + (slot + 1) + " id=" + deviceId);
        }
        if (cb != null) cb.onDisconnected(slot, deviceId);
    }

    @Override
    public void onInputDeviceChanged(int deviceId) {
        InputDevice d = InputDevice.getDevice(deviceId);
        boolean pad = isGamepad(d);
        int slot;
        synchronized (this) {
            slot = slotOf(deviceId);
        }
        if (pad && slot < 0) {
            onInputDeviceAdded(deviceId);
        } else if (!pad && slot >= 0) {
            onInputDeviceRemoved(deviceId);
        }
    }

    static boolean isGamepad(InputDevice d) {
        if (d == null || d.getId() <= 0 || d.isVirtual()) return false;
        int src = d.getSources();
        boolean hasStick = (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
        boolean isPad = (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                && d.getKeyboardType() != InputDevice.KEYBOARD_TYPE_ALPHABETIC;
        return hasStick || isPad;
    }

    private void syncInitial() {
        Arrays.fill(slots, -1);
        int[] ids = InputDevice.getDeviceIds();
        ArrayList<Integer> pads = new ArrayList<>(ids.length);
        for (int id : ids) {
            if (isGamepad(InputDevice.getDevice(id))) pads.add(id);
        }
        Collections.sort(pads);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pads.size() && i < MAX_PLAYERS; i++) {
            int id = pads.get(i);
            slots[i] = id;
            InputDevice d = InputDevice.getDevice(id);
            if (sb.length() > 0) sb.append(", ");
            sb.append("P").append(i + 1).append("=").append(id)
                    .append("(").append(d == null ? "?" : d.getName()).append(")");
        }
        Log.i(TAG, "init gamepads: " + (sb.length() == 0 ? "none" : sb.toString()));
    }

    private void pruneDead() {
        for (int i = 0; i < slots.length; i++) {
            int id = slots[i];
            if (id >= 0 && !isGamepad(InputDevice.getDevice(id))) {
                slots[i] = -1;
                Log.i(TAG, "gamepad pruned: P" + (i + 1) + " id=" + id);
            }
        }
    }

    private int slotOf(int deviceId) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == deviceId) return i;
        }
        return -1;
    }

    private int assignLowestFree(int deviceId) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] < 0) {
                slots[i] = deviceId;
                return i;
            }
        }
        return -1;
    }
}
