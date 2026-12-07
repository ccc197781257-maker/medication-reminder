package com.medreminder.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Set;

/** 应用设置 */
public class SettingsStore {
    private static final String PREFS = "settings";
    private final SharedPreferences sp;

    public SettingsStore(Context context) {
        sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- 提醒间隔 ----
    public int getSnoozeMinutes() {
        return sp.getInt("snooze_minutes", 10);
    }

    public void setSnoozeMinutes(int m) {
        sp.edit().putInt("snooze_minutes", m).apply();
    }

    public int getRepeatMinutes() {
        return sp.getInt("repeat_minutes", 10);
    }

    /**
     * 超时升级为全屏闹钟：到点后超过多少分钟仍未服用，就把普通通知升级成占屏响铃。
     * 默认开启、默认 10 分钟。设为 0 表示关闭（永不影响，只按每味药的单独设置走）。
     */
    public int getEscalateMinutes() {
        return sp.getInt("escalate_minutes", 10);
    }

    public void setEscalateMinutes(int m) {
        sp.edit().putInt("escalate_minutes", m).apply();
    }

    public boolean isEscalateOn() {
        return sp.getInt("escalate_minutes", 10) > 0;
    }

    public void setRepeatMinutes(int m) {
        sp.edit().putInt("repeat_minutes", m).apply();
    }

    // ---- 全屏闹钟铃声 ----
    /** 为空表示跟随系统默认闹钟音 */
    public String getAlarmSoundUri() {
        return sp.getString("alarm_sound_uri", null);
    }

    public void setAlarmSoundUri(String uri) {
        if (uri == null || uri.isEmpty()) {
            sp.edit().remove("alarm_sound_uri").apply();
        } else {
            sp.edit().putString("alarm_sound_uri", uri).apply();
        }
    }

    // ---- 底栏 Tab 可见性 ----
    public boolean isTabVisible(String tab) {
        return sp.getBoolean("tab_" + tab, true);
    }

    public void setTabVisible(String tab, boolean visible) {
        sp.edit().putBoolean("tab_" + tab, visible).apply();
    }

    // ---- 主题模式：0=跟随系统 1=浅色 2=深色 3=壁纸模式 ----
    public int getThemeMode() {
        return sp.getInt("theme_mode", 0);
    }

    public void setThemeMode(int mode) {
        sp.edit().putInt("theme_mode", mode).apply();
    }

    /** 壁纸模式：卡片半透明、遮罩弱化，让背景壁纸可见 */
    public boolean isWallpaperMode() {
        return getThemeMode() == 3;
    }

    // ---- 导航栏样式：0=无背景 1=纯色 2=玻璃模拟 3=玻璃模糊 ----
    public int getNavStyle() {
        return sp.getInt("nav_style", 3);
    }

    public void setNavStyle(int style) {
        sp.edit().putInt("nav_style", style).apply();
    }

    // ---- 应用图标：0=默认蓝 1=绿 2=橙 3=紫 ----
    public int getIconVariant() {
        return sp.getInt("icon_variant", 0);
    }

    public void setIconVariant(int v) {
        sp.edit().putInt("icon_variant", v).apply();
    }

    // ---- 特殊日期前夜提醒 ----
    public boolean isSpecialReminderOn() {
        return sp.getBoolean("special_reminder_on", false);
    }

    public void setSpecialReminderOn(boolean on) {
        sp.edit().putBoolean("special_reminder_on", on).apply();
    }

    /** 前夜提醒的小时，默认 21 点 */
    public int getSpecialReminderHour() {
        return sp.getInt("special_reminder_hour", 21);
    }

    /** 前夜提醒的分钟，默认 0 分 */
    public int getSpecialReminderMinute() {
        return sp.getInt("special_reminder_minute", 0);
    }

    public void setSpecialReminderTime(int hour, int minute) {
        sp.edit()
                .putInt("special_reminder_hour", hour)
                .putInt("special_reminder_minute", minute)
                .apply();
    }

    // ---- 沉浸式状态栏 ----
    public boolean isImmersive() {
        return sp.getBoolean("immersive", true);
    }

    public void setImmersive(boolean b) {
        sp.edit().putBoolean("immersive", b).apply();
    }

    // ---- 安排页视图：0=列表 1=日历 ----
    public int getScheduleView() {
        return sp.getInt("schedule_view", 1);
    }

    public void setScheduleView(int v) {
        sp.edit().putInt("schedule_view", v).apply();
    }

    // ---- 特殊标记星期：存为 JSON 数组字符串，如 "[1,4]"
    // 不用 putStringSet：SharedPreferences 对 Set 会复用内存实例，
    // 且部分 ROM 上 apply() 后立即读回拿到的仍是旧实例，导致设置改不动。
    public Set<String> getSpecialDows() {
        Set<String> result = new java.util.HashSet<>();
        String raw = sp.getString("special_dows_json", null);
        if (raw == null) {
            // 兼容旧版本的 Set 存储
            Set<String> legacy = sp.getStringSet("special_dows", null);
            if (legacy != null) {
                result.addAll(legacy);
                return result;
            }
            // 首次安装的默认值：周三、周六
            result.add("3");
            result.add("6");
            return result;
        }
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                result.add(String.valueOf(arr.getInt(i)));
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    public void setSpecialDows(Set<String> dows) {
        org.json.JSONArray arr = new org.json.JSONArray();
        try {
            java.util.List<Integer> sorted = new java.util.ArrayList<>();
            for (String d : dows) {
                try {
                    sorted.add(Integer.parseInt(d));
                } catch (NumberFormatException ignored) {
                }
            }
            java.util.Collections.sort(sorted);
            for (int d : sorted) arr.put(d);
        } catch (Exception ignored) {
        }
        // 用 commit() 同步落盘，确保紧接着的读回拿到新值
        sp.edit().putString("special_dows_json", arr.toString()).commit();
        // 清掉旧 key，避免被旧逻辑读回覆盖
        sp.edit().remove("special_dows").commit();
    }

    /** 某星期几是否为特殊标记日（1=周一 … 7=周日） */
    public boolean isSpecialDow(int dow1to7) {
        return getSpecialDows().contains(String.valueOf(dow1to7));
    }

    // ---- 底栏选中底色形状：0=圆 1=方 ----
    public int getNavShape() {
        return sp.getInt("nav_shape", 1);
    }

    public void setNavShape(int s) {
        sp.edit().putInt("nav_shape", s).apply();
    }

    // ---- 首页是否显示药片/胶囊图标（关闭后首页不显示，但通知图标仍显示） ----
    public boolean isShowMedIcon() {
        return sp.getBoolean("show_med_icon", true);
    }

    public void setShowMedIcon(boolean b) {
        sp.edit().putBoolean("show_med_icon", b).apply();
    }

    // ---- 第 3 个标签页：0=历史 1=统计（历史保留，可切回） ----
    public int getThirdTab() {
        return sp.getInt("third_tab", 0);
    }

    public void setThirdTab(int v) {
        sp.edit().putInt("third_tab", v).apply();
    }
}
