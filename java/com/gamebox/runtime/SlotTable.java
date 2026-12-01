package com.gamebox.runtime;

import java.util.Arrays;

/**
 * Pure-Java 4-player gamepad slot allocator (1P-4P).
 *
 * Keeps stable per-device slots across disconnects/reconnects: removing 1P leaves
 * 2P in 2P, and reconnecting fills the lowest free slot.
 */
final class SlotTable {

    static final int MAX_PLAYERS = 4;

    interface DeviceProbe {
        int[] deviceIds();
        boolean isGamepad(int deviceId);
    }

    interface Listener {
        void onSlotChanged(int player, boolean connected);
    }

    private final DeviceProbe probe;
    private final int[] slots = new int[MAX_PLAYERS];
    private Listener listener;

    SlotTable(DeviceProbe probe) {
        this.probe = probe;
        Arrays.fill(slots, -1);
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    void reset() {
        Arrays.fill(slots, -1);
        listener = null;
    }

    void syncInitial() {
        Arrays.fill(slots, -1);
        int[] ids = probe.deviceIds();
        if (ids == null || ids.length == 0) return;
        int[] sorted = Arrays.copyOf(ids, ids.length);
        Arrays.sort(sorted);
        for (int i = 0; i < sorted.length; i++) {
            int id = sorted[i];
            if (probe.isGamepad(id)) {
                assignLowestFree(id);
            }
        }
    }

    int portOf(int deviceId) {
        if (deviceId <= 0) return 1;
        int idx = slotOf(deviceId);
        if (idx >= 0) return idx + 1;
        if (!probe.isGamepad(deviceId)) return 1;

        pruneDead();
        int player = assignLowestFree(deviceId);
        if (player > 0) {
            notifyListener(player, true);
            return player;
        }
        return 1;
    }

    void onAdded(int deviceId) {
        if (!probe.isGamepad(deviceId)) return;
        if (slotOf(deviceId) >= 0) return;
        pruneDead();
        int player = assignLowestFree(deviceId);
        if (player > 0) {
            notifyListener(player, true);
        }
    }

    void onRemoved(int deviceId) {
        int idx = slotOf(deviceId);
        if (idx < 0) return;
        slots[idx] = -1;
        notifyListener(idx + 1, false);
    }

    void onChanged(int deviceId) {
        if (probe.isGamepad(deviceId)) {
            if (slotOf(deviceId) < 0) {
                pruneDead();
                int player = assignLowestFree(deviceId);
                if (player > 0) {
                    notifyListener(player, true);
                }
            }
        } else {
            onRemoved(deviceId);
        }
    }

    int[] snapshot() {
        return Arrays.copyOf(slots, slots.length);
    }

    private void pruneDead() {
        for (int i = 0; i < MAX_PLAYERS; i++) {
            int id = slots[i];
            if (id != -1 && !probe.isGamepad(id)) {
                slots[i] = -1;
            }
        }
    }

    private int slotOf(int deviceId) {
        if (deviceId <= 0) return -1;
        for (int i = 0; i < MAX_PLAYERS; i++) {
            if (slots[i] == deviceId) return i;
        }
        return -1;
    }

    private int assignLowestFree(int deviceId) {
        for (int i = 0; i < MAX_PLAYERS; i++) {
            if (slots[i] == -1) {
                slots[i] = deviceId;
                return i + 1;
            }
        }
        return -1;
    }

    private void notifyListener(int player, boolean connected) {
        if (listener != null) {
            listener.onSlotChanged(player, connected);
        }
    }
}
