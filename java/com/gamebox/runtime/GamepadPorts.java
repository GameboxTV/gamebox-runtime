package com.gamebox.runtime;

import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.InputDevice;

/**
 * Thin Android InputManager adapter delegating player slot assignment (1P-4P)
 * to {@link SlotTable}.
 */
public final class GamepadPorts implements InputManager.InputDeviceListener {

    private static final String TAG = "GameboxRuntime";

    interface Listener {
        void onPortChanged(int player, boolean connected);
    }

    private InputManager inputManager;
    private SlotTable table;

    private static boolean isGamepad(InputDevice dev) {
        if (dev == null) return false;
        int src = dev.getSources();
        if ((src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            return true;
        }
        return (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                && dev.getKeyboardType() != InputDevice.KEYBOARD_TYPE_ALPHABETIC;
    }

    synchronized void attach(Context ctx, final Listener listener) {
        detach();
        final InputManager im = ctx == null
                ? null
                : (InputManager) ctx.getApplicationContext().getSystemService(Context.INPUT_SERVICE);
        if (im == null) return;

        inputManager = im;
        table = new SlotTable(new SlotTable.DeviceProbe() {
            @Override
            public int[] deviceIds() {
                return InputDevice.getDeviceIds();
            }

            @Override
            public boolean isGamepad(int deviceId) {
                return GamepadPorts.isGamepad(im.getInputDevice(deviceId));
            }
        });
        table.setListener(new SlotTable.Listener() {
            @Override
            public void onSlotChanged(int player, boolean connected) {
                Log.i(TAG, "pad " + player + "P " + (connected ? "connected" : "disconnected"));
                if (listener != null) {
                    listener.onPortChanged(player, connected);
                }
            }
        });
        table.syncInitial();
        im.registerInputDeviceListener(this, new Handler(Looper.getMainLooper()));
    }

    synchronized void detach() {
        if (inputManager != null) {
            try {
                inputManager.unregisterInputDeviceListener(this);
            } catch (Throwable ignored) {
            }
            inputManager = null;
        }
        if (table != null) {
            table.reset();
            table = null;
        }
    }

    synchronized int portOf(int deviceId) {
        return table == null ? 1 : table.portOf(deviceId);
    }

    @Override
    public synchronized void onInputDeviceAdded(int deviceId) {
        if (table != null) {
            table.onAdded(deviceId);
        }
    }

    @Override
    public synchronized void onInputDeviceRemoved(int deviceId) {
        if (table != null) {
            table.onRemoved(deviceId);
        }
    }

    @Override
    public synchronized void onInputDeviceChanged(int deviceId) {
        if (table != null) {
            table.onChanged(deviceId);
        }
    }
}
