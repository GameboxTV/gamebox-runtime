package com.gamebox.runtime;

import android.content.Intent;

/**
 * Single source of truth for the GameBox host <-> runtime IPC contract:
 * Intent actions, component names, `gb.*` extras, and encode/decode helpers.
 *
 * Note on current live behavior vs gamebox docs/runtime-protocol.md:
 * - {@link #buildMenuIntent} forwards `gb.rom` and {@link #buildPadEventIntent} emits `gb.pad`
 *   (both are consumed live by the host FlashMenuActivity/EventReceiver).
 * - Terminal Activity `setResult` (`gb.outcome`/`gb.playedMs`) is deferred until the host consumes it.
 */
final class HostProtocol {

    static final int SCHEMA_VERSION = 1;

    static final String HOST_PACKAGE = "org.local.gamebox";
    static final String HOST_MENU_ACTIVITY = "org.local.gamebox.FlashMenuActivity";

    static final String ACTION_COMMAND = "org.local.gamebox.action.RUNTIME_COMMAND";
    static final String ACTION_EVENT = "org.local.gamebox.action.RUNTIME_EVENT";

    static final String EXTRA_SCHEMA = "gb.schema";
    static final String EXTRA_SESSION = "gb.session";
    static final String EXTRA_GAME_ID = "gb.gameid";
    static final String EXTRA_KEYMAP = "gb.keymap";
    static final String EXTRA_THEME = "gb.theme";
    static final String EXTRA_ROM = "gb.rom";
    static final String EXTRA_CMD = "gb.cmd";
    static final String EXTRA_EVENT = "gb.event";
    static final String EXTRA_MODE = "gb.mode";
    static final String EXTRA_PAD = "gb.pad";

    static final String CMD_MODE = "mode";
    static final String CMD_KEYMAP = "keymap";
    static final String CMD_EXIT = "exit";

    static final String EVENT_MODE = "mode";
    static final String EVENT_PAD = "pad";

    private HostProtocol() {}

    static final class LaunchSpec {
        final String session;
        final String rom;
        final String themeHex;
        final int[] keymap;

        LaunchSpec(String session, String rom, String themeHex, int[] keymap) {
            this.session = session;
            this.rom = rom;
            this.themeHex = themeHex;
            this.keymap = keymap;
        }
    }

    static final class CommandSpec {
        final String session;
        final String cmd;
        final int[] keymap;

        CommandSpec(String session, String cmd, int[] keymap) {
            this.session = session;
            this.cmd = cmd;
            this.keymap = keymap;
        }
    }

    static LaunchSpec parseLaunchIntent(Intent intent) {
        if (intent == null) {
            return new LaunchSpec(null, null, null, null);
        }
        return new LaunchSpec(
                intent.getStringExtra(EXTRA_SESSION),
                intent.getDataString(),
                intent.getStringExtra(EXTRA_THEME),
                intent.getIntArrayExtra(EXTRA_KEYMAP));
    }

    static CommandSpec parseCommandIntent(Intent intent) {
        if (intent == null) {
            return new CommandSpec(null, null, null);
        }
        return new CommandSpec(
                intent.getStringExtra(EXTRA_SESSION),
                intent.getStringExtra(EXTRA_CMD),
                intent.getIntArrayExtra(EXTRA_KEYMAP));
    }

    static Intent buildMenuIntent(String session, String rom) {
        Intent menu = new Intent();
        menu.setClassName(HOST_PACKAGE, HOST_MENU_ACTIVITY);
        menu.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        menu.putExtra(EXTRA_SCHEMA, SCHEMA_VERSION);
        if (session != null) menu.putExtra(EXTRA_SESSION, session);
        if (rom != null) menu.putExtra(EXTRA_ROM, rom);
        return menu;
    }

    static Intent buildModeEventIntent(String session, String mode) {
        return buildEventIntent(session, EVENT_MODE, mode, null);
    }

    static Intent buildPadEventIntent(String session, int player, boolean connected) {
        String label = player + "P " + (connected ? "\u5df2\u8fde\u63a5" : "\u5df2\u65ad\u5f00");
        return buildEventIntent(session, EVENT_PAD, null, label);
    }

    static Intent buildEventIntent(String session, String event, String mode, String pad) {
        Intent ev = new Intent(ACTION_EVENT);
        ev.setPackage(HOST_PACKAGE);
        ev.putExtra(EXTRA_SCHEMA, SCHEMA_VERSION);
        if (session != null) ev.putExtra(EXTRA_SESSION, session);
        if (event != null) ev.putExtra(EXTRA_EVENT, event);
        if (mode != null) ev.putExtra(EXTRA_MODE, mode);
        if (pad != null) ev.putExtra(EXTRA_PAD, pad);
        return ev;
    }
}
