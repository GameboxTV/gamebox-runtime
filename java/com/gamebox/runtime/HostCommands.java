package com.gamebox.runtime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class HostCommands extends BroadcastReceiver {

    private static final String TAG = "GameboxRuntime";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null || !HostProtocol.ACTION_COMMAND.equals(intent.getAction())) {
            return;
        }
        HostProtocol.CommandSpec cmd = HostProtocol.parseCommandIntent(intent);
        Log.i(TAG, "host cmd=" + cmd.cmd);
        KeymapRouter.onHostCommand(intent);
    }
}
