package com.gamebox.runtime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-JDK host unit tests (run via `javac` + `java -ea`) for SlotTable and InputSession.
 */
public final class RuntimeTests {

    private static final class FakeProbe implements SlotTable.DeviceProbe {
        final List<Integer> order = new ArrayList<Integer>();
        final Set<Integer> pads = new HashSet<Integer>();

        void setPad(int id, boolean present) {
            if (!order.contains(id)) order.add(id);
            if (present) pads.add(id);
            else pads.remove(id);
        }

        void addKeyboard(int id) {
            if (!order.contains(id)) order.add(id);
            pads.remove(id);
        }

        @Override
        public int[] deviceIds() {
            int[] out = new int[order.size()];
            for (int i = 0; i < order.size(); i++) out[i] = order.get(i);
            return out;
        }

        @Override
        public boolean isGamepad(int deviceId) {
            return pads.contains(deviceId);
        }
    }

    public static void main(String[] args) {
        testSlotTableSyncAndStability();
        testSlotTablePruneCapAndChanged();
        testInputSessionConfigureAndColors();
        testInputSessionControlAndMouseKeys();
        testInputSessionKeymapAndPassthrough();
        testInputSessionStickAndHostCommands();
        System.out.println("PASS: all RuntimeTests checks succeeded.");
    }

    private static void testSlotTableSyncAndStability() {
        FakeProbe probe = new FakeProbe();
        probe.addKeyboard(5);
        probe.setPad(30, true);
        probe.setPad(10, true);
        probe.setPad(20, true);

        final List<String> events = new ArrayList<String>();
        SlotTable table = new SlotTable(probe);
        table.setListener(new SlotTable.Listener() {
            @Override
            public void onSlotChanged(int player, boolean connected) {
                events.add(player + ":" + connected);
            }
        });

        table.syncInitial();
        assertTrue(events.isEmpty(), "syncInitial must not emit hotplug events");
        assertArrayEquals(new int[]{10, 20, 30, -1}, table.snapshot(), "initial slots sorted ascending");
        assertEq(1, table.portOf(10), "id 10 -> 1P");
        assertEq(2, table.portOf(20), "id 20 -> 2P");
        assertEq(3, table.portOf(30), "id 30 -> 3P");
        assertEq(1, table.portOf(5), "non-gamepad falls back to 1P");
        assertEq(1, table.portOf(-1), "negative deviceId falls back to 1P");

        // Unplug 1P: 2P and 3P must keep their slots.
        probe.setPad(10, false);
        table.onRemoved(10);
        assertArrayEquals(new int[]{-1, 20, 30, -1}, table.snapshot(), "2P/3P stay pinned after 1P unplug");
        assertEq(2, table.portOf(20), "20 remains 2P");
        assertEq(3, table.portOf(30), "30 remains 3P");

        // Reconnect / new gamepad takes lowest free slot (1P).
        probe.setPad(40, true);
        table.onAdded(40);
        assertArrayEquals(new int[]{40, 20, 30, -1}, table.snapshot(), "new pad takes lowest free slot 1P");
        assertEq(2, events.size(), "expected disconnect + connect notifications");
        assertTrue("1:false".equals(events.get(0)), "first event 1P disconnected");
        assertTrue("1:true".equals(events.get(1)), "second event 1P connected");
    }

    private static void testSlotTablePruneCapAndChanged() {
        FakeProbe probe = new FakeProbe();
        probe.setPad(1, true);
        probe.setPad(2, true);
        probe.setPad(3, true);
        probe.setPad(4, true);

        final List<String> events = new ArrayList<String>();
        SlotTable table = new SlotTable(probe);
        table.setListener(new SlotTable.Listener() {
            @Override
            public void onSlotChanged(int player, boolean connected) {
                events.add(player + ":" + connected);
            }
        });
        table.syncInitial();

        // 5th pad cannot displace 1P..4P; falls back to 1P.
        probe.setPad(5, true);
        assertEq(1, table.portOf(5), "5th pad falls back to 1P when full");
        assertArrayEquals(new int[]{1, 2, 3, 4}, table.snapshot(), "1P-4P unchanged when full");

        // Pad 2 vanishes without onRemoved; pruning frees slot 2 for pad 5 on next lookup.
        probe.setPad(2, false);
        assertEq(2, table.portOf(5), "pruneDead frees slot 2 for pad 5");
        assertArrayEquals(new int[]{1, 5, 3, 4}, table.snapshot(), "pad 5 reclaimed dead slot 2");

        // onChanged turning gamepad off removes it, turning back on restores lowest slot.
        events.clear();
        probe.setPad(3, false);
        table.onChanged(3);
        assertArrayEquals(new int[]{1, 5, -1, 4}, table.snapshot(), "onChanged non-gamepad frees slot 3");
        probe.setPad(3, true);
        table.onChanged(3);
        assertArrayEquals(new int[]{1, 5, 3, 4}, table.snapshot(), "onChanged gamepad restores slot 3");
        assertEq(2, events.size(), "onChanged emitted off/on");
        assertTrue("3:false".equals(events.get(0)) && "3:true".equals(events.get(1)), "onChanged events");
    }

    private static void testInputSessionConfigureAndColors() {
        assertEq(0xFFE57373, InputSession.parseColor("#E57373", 0), "6-digit hex color");
        assertEq(0x80112233, InputSession.parseColor("#80112233", 0), "8-digit argb color");
        assertEq(InputSession.DEFAULT_CURSOR_COLOR,
                InputSession.parseColor("bad", InputSession.DEFAULT_CURSOR_COLOR), "invalid color fallback");

        InputSession s = new InputSession();
        s.configure("sess-1", "file:///a.swf", "#E57373", new int[]{0, 96, 38}, 1920, 1080);
        assertTrue(s.isMouseMode(), "launch defaults to mouse mode");
        assertTrue("sess-1".equals(s.sessionId()), "session id set");
        assertTrue("file:///a.swf".equals(s.romUri()), "rom uri set");
        assertEq(0xFFE57373, s.cursorColor(), "parsed cursor color");
        assertFloatEq(960f, s.cursorX(), "centered X");
        assertFloatEq(540f, s.cursorY(), "centered Y");
    }

    private static void testInputSessionControlAndMouseKeys() {
        InputSession s = new InputSession();
        // Map 1P (player=0) X (99) -> U (49)
        s.configure("s1", "rom", null, new int[]{0, 99, 49}, 1280, 720);

        // GUIDE / MENU
        assertTrue(s.handleKey(0, InputSession.KEY_BUTTON_MODE, true, 0, 1280, 720).kind
                == InputSession.KeyDecision.Kind.OPEN_MENU, "GUIDE opens menu on down");
        assertTrue(s.handleKey(0, InputSession.KEY_BUTTON_MODE, false, 0, 1280, 720).kind
                == InputSession.KeyDecision.Kind.SWALLOW, "GUIDE swallowed on up");
        assertTrue(s.handleKey(0, InputSession.KEY_MENU, true, 0, 1280, 720).kind
                == InputSession.KeyDecision.Kind.OPEN_MENU, "MENU opens menu on down");

        // System keys swallowed
        assertTrue(s.handleKey(0, InputSession.KEY_BACK, true, 0, 1280, 720).kind
                == InputSession.KeyDecision.Kind.SWALLOW, "BACK swallowed");
        assertTrue(s.handleKey(0, InputSession.KEY_HOME, true, 0, 1280, 720).kind
                == InputSession.KeyDecision.Kind.SWALLOW, "HOME swallowed");
        assertTrue(s.handleKey(0, InputSession.KEY_APP_SWITCH, true, 0, 1280, 720).kind
                == InputSession.KeyDecision.Kind.SWALLOW, "APP_SWITCH swallowed");

        // Mouse DPAD steps + acceleration + clamping
        InputSession.KeyDecision d1 = s.handleKey(0, InputSession.KEY_DPAD_RIGHT, true, 0, 1280, 720);
        assertTrue(d1.kind == InputSession.KeyDecision.Kind.CURSOR_MOVE, "DPAD right moves cursor");
        assertFloatEq(652f, d1.cursorX, "tap step is +12");

        InputSession.KeyDecision d2 = s.handleKey(0, InputSession.KEY_DPAD_RIGHT, true, 20, 1280, 720);
        assertFloatEq(680f, d2.cursorX, "repeat step capped at +28");

        s.moveCursor(2000f, -2000f, 1280, 720);
        assertFloatEq(1279f, s.cursorX(), "cursor X clamped to width-1");
        assertFloatEq(0f, s.cursorY(), "cursor Y clamped to 0");

        // Mouse A / B clicks
        InputSession.KeyDecision aDown = s.handleKey(0, InputSession.KEY_BUTTON_A, true, 0, 1280, 720);
        assertTrue(aDown.kind == InputSession.KeyDecision.Kind.MOUSE_CLICK && !aDown.rightClick, "A -> left click");
        InputSession.KeyDecision bDown = s.handleKey(0, InputSession.KEY_BUTTON_B, true, 0, 1280, 720);
        assertTrue(bDown.kind == InputSession.KeyDecision.Kind.MOUSE_CLICK && bDown.rightClick, "B -> right click");
        assertTrue(s.handleKey(0, InputSession.KEY_BUTTON_A, false, 0, 1280, 720).kind
                == InputSession.KeyDecision.Kind.SWALLOW, "A up swallowed");

        // Mapped non-mouse gamepad key (X=99) still remaps in mouse mode
        InputSession.KeyDecision xMapped = s.handleKey(0, 99, true, 0, 1280, 720);
        assertTrue(xMapped.kind == InputSession.KeyDecision.Kind.DISPATCH_KEY
                && xMapped.virtualKeyboard && xMapped.keyCode == 49, "mapped X passes in mouse mode");

        // SELECT toggles mouse <-> keys
        assertTrue(s.handleKey(0, InputSession.KEY_BUTTON_SELECT, true, 0, 1280, 720).kind
                == InputSession.KeyDecision.Kind.TOGGLE_MODE, "SELECT toggles mode");
        assertTrue(!s.isMouseMode(), "now keys mode");
        assertTrue("keys".equals(s.mode()), "mode string keys");
    }

    private static void testInputSessionKeymapAndPassthrough() {
        InputSession s = new InputSession();
        // 1P (player=0) BUTTON_A (96) -> J (38); 2P (player=1) BUTTON_A (96) -> NUMPAD_1 (145)
        s.configure("s2", "rom", null, new int[]{0, 96, 38, 1, 96, 145}, 1280, 720);
        s.applyHostCommand("s2", "mode", null); // switch to keys mode
        assertTrue(!s.isMouseMode(), "switched to keys mode");

        InputSession.KeyDecision p1 = s.handleKey(0, InputSession.KEY_BUTTON_A, true, 0, 1280, 720);
        assertTrue(p1.kind == InputSession.KeyDecision.Kind.DISPATCH_KEY && p1.virtualKeyboard && p1.keyCode == 38,
                "1P A -> J");

        InputSession.KeyDecision p2 = s.handleKey(1, InputSession.KEY_BUTTON_A, true, 0, 1280, 720);
        assertTrue(p2.kind == InputSession.KeyDecision.Kind.DISPATCH_KEY && p2.virtualKeyboard && p2.keyCode == 145,
                "2P A -> NUMPAD_1");

        // Passthrough whitelist
        InputSession.KeyDecision up = s.handleKey(0, InputSession.KEY_DPAD_UP, true, 0, 1280, 720);
        assertTrue(up.kind == InputSession.KeyDecision.Kind.DISPATCH_KEY && !up.virtualKeyboard
                && up.keyCode == InputSession.KEY_DPAD_UP, "unmapped DPAD passes through directly");
        InputSession.KeyDecision space = s.handleKey(0, InputSession.KEY_SPACE, true, 0, 1280, 720);
        assertTrue(space.kind == InputSession.KeyDecision.Kind.DISPATCH_KEY && !space.virtualKeyboard,
                "SPACE passes through");

        // Unmapped non-whitelisted key swallowed
        assertTrue(s.handleKey(0, 99, true, 0, 1280, 720).kind == InputSession.KeyDecision.Kind.SWALLOW,
                "unmapped button X swallowed");
    }

    private static void testInputSessionStickAndHostCommands() {
        InputSession s = new InputSession();
        s.configure("sess-active", "rom", null, new int[]{0, 96, 38}, 1280, 720);

        // Non-pad source ignored
        assertTrue(!s.updateStick(false, 1f, 0f, 0f, 0f), "non-pad ignored");
        // Inside deadzone
        assertTrue(!s.updateStick(true, 0.19f, -0.19f, 0f, 0f), "inside deadzone ignored");
        // HAT fallback when analog centered
        assertTrue(s.updateStick(true, 0f, 0f, 1.0f, 0f), "HAT fallback activates stick");
        assertTrue(s.stepStick(0.05f, 1280, 720), "stepStick moves cursor");
        assertFloatEq(640f + 520f * 0.05f, s.cursorX(), "HAT max right integrates at 520 px/s");

        // Mismatched session ignored
        assertTrue(s.applyHostCommand("sess-other", "exit", null) == InputSession.HostAction.NONE,
                "stale session command ignored");
        assertTrue(s.applyHostCommand("sess-other", "mode", null) == InputSession.HostAction.NONE,
                "stale session mode ignored");

        // Matching session hot-replaces and clears keymap
        assertTrue(s.applyHostCommand("sess-active", "keymap", new int[]{0, 19, 51})
                == InputSession.HostAction.KEYMAP_UPDATED, "keymap update accepted");
        assertArrayEquals(new int[]{0, 19, 51}, s.keymapSnapshot(), "keymap replaced");
        assertTrue(s.applyHostCommand("sess-active", "keymap", new int[]{})
                == InputSession.HostAction.KEYMAP_UPDATED, "empty keymap clears");
        assertTrue(s.keymapSnapshot() == null, "keymap cleared");

        // Mode toggle zeros stick and exits properly
        assertTrue(s.applyHostCommand("sess-active", "mode", null) == InputSession.HostAction.TOGGLE_MODE,
                "mode command toggles");
        assertTrue(!s.isMouseMode() && !s.hasStickVelocity(), "switching to keys stops stick");
        assertTrue(s.applyHostCommand("sess-active", "exit", null) == InputSession.HostAction.EXIT,
                "exit command accepted");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEq(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + ": expected " + expected + ", got " + actual);
        }
    }

    private static void assertFloatEq(float expected, float actual, String msg) {
        if (Math.abs(expected - actual) > 0.01f) {
            throw new AssertionError(msg + ": expected " + expected + ", got " + actual);
        }
    }

    private static void assertArrayEquals(int[] expected, int[] actual, String msg) {
        if (!Arrays.equals(expected, actual)) {
            throw new AssertionError(msg + ": expected " + Arrays.toString(expected)
                    + ", got " + Arrays.toString(actual));
        }
    }
}
