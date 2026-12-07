package com.medreminder.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/** 应用图标切换（基于 activity-alias） */
public class IconSwitcher {

    private static final String[] ALIASES = {
            "com.medreminder.app.icon_blue",
            "com.medreminder.app.icon_green",
            "com.medreminder.app.icon_orange",
            "com.medreminder.app.icon_purple",
            "com.medreminder.app.icon_red",
            "com.medreminder.app.icon_teal",
            "com.medreminder.app.icon_dark",
            "com.medreminder.app.icon_pink"
    };

    /**
     * 图标名称，与 ALIASES 一一对应。
     *
     * 2.7.1 起所有变体都已统一为「黑底白胶囊」，8 个配色完全是同一个图标，
     * 因此这里只保留一项 —— 设置页不再展示一堆没有区别的颜色名。
     * ALIASES 数组仍然保留 8 个：删掉组件会让桌面上正在使用的图标失效。
     */
    public static final String[] NAMES = {
            "黑白"
    };

    public static int count() {
        return NAMES.length;
    }

    public static void apply(Context context, int variant) {
        if (variant < 0 || variant >= ALIASES.length) variant = 0;
        PackageManager pm = context.getPackageManager();
        for (int i = 0; i < ALIASES.length; i++) {
            ComponentName cn = new ComponentName(context.getPackageName(), ALIASES[i]);
            int state = (i == variant)
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            try {
                pm.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP);
            } catch (Throwable ignored) {
            }
        }
    }
}
