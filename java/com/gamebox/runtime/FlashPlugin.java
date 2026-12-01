package com.gamebox.runtime;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/**
 * 插件"宿主"服务：只用来让 Gecko 的插件发现（{@code android.webkit.PLUGIN}）认出这个包。
 *
 * <p>Fennec 的 `GeckoAppShell.getPluginDirectories()` 会去找带 `android.webkit.PLUGIN` 服务、
 * `type=native` meta-data、并且申请了 `android.webkit.permission.PLUGIN` 的包，
 * 然后把 **`<该包 dataDir>/lib`** 当作插件（`libflashplayer.so`）目录。
 * 我们在自己的包里声明这个服务，就不用再装 Adobe 那个独立的 Flash 插件 APK。
 *
 * <p>这个类不做任何事：Gecko 只 `loadClass` 一下确认能加载。
 */
public class FlashPlugin extends Service {
    @Override public IBinder onBind(Intent intent) { return null; }
}