package com.gamebox.runtime;

import android.content.Context;
import android.util.Log;

import java.io.File;

/**
 * Flash 插件的"随包自带"引导。
 *
 * <p>两个事实决定了实现方式：
 * <ol>
 *   <li>Fennec 的插件发现（{@code GeckoAppShell.getPluginDirectories()}）默认把
 *       {@code <本包 dataDir>/lib} 当插件目录，但那个目录属于 system、App 写不进去；</li>
 *   <li>插件的 {@code .so} 必须由**系统 bionic** 加载（4.4 允许 TEXTREL），
 *       而 Gecko 自己的链接器会拒绝 TEXTREL。</li>
 * </ol>
 *
 * 所以：{@code .so} 放在 APK 的 {@code lib/} 里（安装后位于 {@code nativeLibraryDir}，属主是本 App），
 * 再把 Gecko 的插件目录直接指到那里（{@link #pluginDirs()}）。
 * 这样就不用再装 Adobe 那个独立插件包，也不用往 system 拥有的目录里写东西。
 */
public final class PluginBootstrap {

    private static final String TAG = "GameboxPlugin";

    private PluginBootstrap() {
    }

    /** GeckoApplication.onCreate 时登记，供 {@link #pluginDirs()} 使用。 */
    public static void ensure(Context ctx) {
        sCtx = ctx;
        try {
            Log.i(TAG, "nativeLibraryDir = " + ctx.getApplicationInfo().nativeLibraryDir
                    + " hasFlash=" + hasFlash(ctx));
        } catch (Throwable t) {
            Log.w(TAG, "ensure failed: " + t);
        }
    }

    /** Gecko 的插件目录（见类注释）。 */
    public static String[] pluginDirs() {
        String dir = null;
        Context c = sCtx;
        if (c != null) {
            dir = c.getApplicationInfo().nativeLibraryDir;
        }
        if (dir == null) {
            dir = reflectNativeDir();
        }
        if (dir == null) {
            Log.w(TAG, "pluginDirs: 拿不到 nativeLibraryDir，插件不可用");
            return new String[0];
        }
        Log.i(TAG, "plugin dirs = " + dir);
        return new String[]{dir};
    }

    private static volatile Context sCtx;

    private static boolean hasFlash(Context ctx) {
        return new File(ctx.getApplicationInfo().nativeLibraryDir, "libflashplayer.so").isFile();
    }

    /** 兜底：从 GeckoAppShell 的静态字段拿 context（正常路径用不到）。 */
    private static String reflectNativeDir() {
        try {
            Class<?> cls = Class.forName("org.mozilla.gecko.GeckoAppShell");
            java.lang.reflect.Field f = cls.getDeclaredField("sApplicationContext");
            f.setAccessible(true);
            Context c = (Context) f.get(null);
            return c == null ? null : c.getApplicationInfo().nativeLibraryDir;
        } catch (Throwable t) {
            Log.w(TAG, "reflect native dir failed: " + t);
            return null;
        }
    }
}