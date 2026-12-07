package com.medreminder.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/**
 * 服药历史记录（永久保留）。
 * 键格式：yyyy-MM-dd_HH-mm → 药id集合
 * 另存一份 medId → 药名 的映射，供历史页显示。
 */
public class HistoryStore {
    private static final String PREFS = "history";
    private static final String PREFS_NAMES = "history_names";
    /** 实际点击「已服用」的时刻（毫秒），键 = 计划键 + "#" + 药id */
    private static final String PREFS_TAKEN_AT = "history_taken_at";

    private final SharedPreferences sp;
    private final SharedPreferences spNames;
    private final SharedPreferences spTakenAt;
    private final Context appCtx;

    public HistoryStore(Context context) {
        appCtx = context.getApplicationContext();
        sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        spNames = appCtx.getSharedPreferences(PREFS_NAMES, Context.MODE_PRIVATE);
        spTakenAt = appCtx.getSharedPreferences(PREFS_TAKEN_AT, Context.MODE_PRIVATE);
    }

    private String key(long medId, int year, int month, int day, int hour, int minute) {
        return String.format(java.util.Locale.US, "%04d-%02d-%02d_%02d-%02d",
                year, month, day, hour, minute);
    }

    /** 记录某药在某个时间点已服用（同时记录药名） */
    public void markTaken(long medId, int year, int month, int day, int hour, int minute) {
        String k = key(medId, year, month, day, hour, minute);
        Set<String> set = new HashSet<>(sp.getStringSet(k, new HashSet<String>()));
        set.add(String.valueOf(medId));
        sp.edit().putStringSet(k, set).apply();

        // 记录药名
        String name = lookupName(medId);
        if (name != null && !name.isEmpty()) {
            spNames.edit().putString("id_" + medId, name).apply();
        }

        // 记录「实际点击已服用」的时刻，供历史页显示几点几分点的
        spTakenAt.edit().putLong(k + "#" + medId, System.currentTimeMillis()).apply();
        DataVersion.bump();
    }

    /**
     * 取某条记录里某药的实际点击时刻（毫秒）。
     * 老版本从未记录过，返回 0；历史页遇到 0 就不显示这一项。
     */
    public long getTakenAt(String planKey, long medId) {
        return spTakenAt.getLong(planKey + "#" + medId, 0L);
    }

    /** 该时间点的记录里，最早的一次实际点击时刻（毫秒），0 表示全都没记录 */
    public long getEarliestTakenAt(String planKey, java.util.Set<String> medIds) {
        if (medIds == null) return 0L;
        long best = 0L;
        for (String sid : medIds) {
            try {
                long t = getTakenAt(planKey, Long.parseLong(sid));
                if (t > 0 && (best == 0L || t < best)) best = t;
            } catch (NumberFormatException ignored) {
            }
        }
        return best;
    }

    /** 从用药计划里查药名 */
    private String lookupName(long medId) {
        try {
            for (Medication m : new MedStore(appCtx).loadAll()) {
                if (m.id == medId) return m.name;
            }
        } catch (Throwable ignored) {
        }
        return spNames.getString("id_" + medId, null);
    }

    /** 取某药已记录的名字 */
    public String getName(long medId) {
        return spNames.getString("id_" + medId, null);
    }

    /** 某药在某个时间点是否已服用 */
    public boolean isTaken(long medId, int year, int month, int day, int hour, int minute) {
        String k = key(medId, year, month, day, hour, minute);
        Set<String> set = sp.getStringSet(k, new HashSet<String>());
        return set != null && set.contains(String.valueOf(medId));
    }

    /** 撤销某药某个时间点的服用记录 */
    public void unmarkTaken(long medId, int year, int month, int day, int hour, int minute) {
        String k = key(medId, year, month, day, hour, minute);
        Set<String> set = new HashSet<>(sp.getStringSet(k, new HashSet<String>()));
        set.remove(String.valueOf(medId));
        sp.edit().putStringSet(k, set).apply();
        // 一并清掉实际点击时刻，避免撤销后还留着一个时间
        spTakenAt.edit().remove(k + "#" + medId).apply();
        DataVersion.bump();
    }
}
