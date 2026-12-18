package com.lsp.gesturebar;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** 把设置页选的模式提供给 hook 进程读（不依赖 LSPosed 服务连接）。 */
public class ModeProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if ("getMode".equals(method) && getContext() != null) {
            int mode = getContext().getSharedPreferences("config", 0).getInt("mode", 1);
            // 每 App 单独模式优先于全局（0=跟随全局）
            if (arg != null) {
                int perApp = getContext().getSharedPreferences("app_modes", 0)
                        .getInt(arg, 0);
                if (perApp >= 1 && perApp <= 3) mode = perApp;
            }
            Bundle b = new Bundle();
            b.putInt("mode", mode >= 1 && mode <= 3 ? mode : 1);
            // 手动填色（按 App 存，0 = 无手动色，走动态取色）
            int manual = arg == null ? 0 : getContext()
                    .getSharedPreferences("manual_colors", 0).getInt(arg, 0);
            b.putInt("manualColor", manual);
            return b;
        }
        if ("report".equals(method) && getContext() != null && arg != null) {
            getContext().getSharedPreferences("reports", 0).edit()
                    .putLong(arg, System.currentTimeMillis()).commit();
            return new Bundle();
        }
        return null;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
