package com.gamebox.runtime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 收宿主的命令（{@code org.local.gamebox.action.RUNTIME_COMMAND}）。
 *
 * <p>菜单在宿主那边画（GameBox 的透明 Activity + 同一个 ActionMenu），
 * 选中后回到这里执行：切模式 / 学习键位 / 退出。
 */
public class HostCommands extends BroadcastReceiver {

    private static final String TAG = "GameboxRuntime";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String cmd = intent.getStringExtra("gb.cmd");
        Log.i(TAG, "host cmd: " + cmd);
        KeymapRouter.onHostCommand(cmd);
    }
}