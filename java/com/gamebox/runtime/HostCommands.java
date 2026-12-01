package com.gamebox.runtime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 收宿主的命令（{@code org.local.gamebox.action.RUNTIME_COMMAND}）。
 *
 * <p>菜单在宿主那边画（GameBox 的透明 Activity + 同一个 ActionMenu），
 * 选中后回到这里执行：切模式 / 更新键位 / 退出。
 */
public class HostCommands extends BroadcastReceiver {

    private static final String TAG = "GameboxRuntime";
    private static final String ACTION_COMMAND = "org.local.gamebox.action.RUNTIME_COMMAND";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_COMMAND.equals(intent.getAction())) return;
        Log.i(TAG, "host cmd: " + intent.getStringExtra("gb.cmd"));
        KeymapRouter.onHostCommand(intent);
    }
}
