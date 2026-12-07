package com.medreminder.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 用药计划的本地存储（SharedPreferences + JSON）。
 * 纯本地，无网络。
 */
public class MedStore {
    private static final String PREFS = "medications";
    private static final String KEY_MEDS = "meds";
    private static final String KEY_NEXT_ID = "next_id";

    private final SharedPreferences sp;

    public MedStore(Context context) {
        sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized List<Medication> loadAll() {
        List<Medication> list = new ArrayList<>();
        String json = sp.getString(KEY_MEDS, "[]");
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Medication m = new Medication(
                        o.getLong("id"),
                        o.getString("name"),
                        o.optString("dosage", ""),
                        o.getInt("hour"),
                        o.getInt("minute"),
                        o.getInt("repeatMode"),
                        o.getInt("weekdays")
                );
                // 颜色/形状：有保存就用保存的，否则按药名 hash（保持向后兼容）
                int h = Math.abs(m.name.hashCode());
                m.color = o.optInt("color", h % 6);
                m.shape = o.optInt("shape", (h / 6) % 2);
                m.loud = o.optBoolean("loud", false);
                list.add(m);
            }
        } catch (Exception ignored) {}
        return list;
    }

    public synchronized void saveAll(List<Medication> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Medication m : list) {
                JSONObject o = new JSONObject();
                o.put("id", m.id);
                o.put("name", m.name);
                o.put("dosage", m.dosage == null ? "" : m.dosage);
                o.put("hour", m.hour);
                o.put("minute", m.minute);
                o.put("repeatMode", m.repeatMode);
                o.put("weekdays", m.weekdays);
                o.put("color", m.color);
                o.put("shape", m.shape);
                o.put("loud", m.loud);
                arr.put(o);
            }
        } catch (Exception ignored) {}
        sp.edit().putString(KEY_MEDS, arr.toString()).apply();
        DataVersion.bump();
    }

    public synchronized Medication add(Medication m) {
        List<Medication> list = loadAll();
        m.id = sp.getLong(KEY_NEXT_ID, 1);
        sp.edit().putLong(KEY_NEXT_ID, m.id + 1).apply();
        list.add(m);
        saveAll(list);
        return m;
    }

    public synchronized void update(Medication m) {
        List<Medication> list = loadAll();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == m.id) {
                list.set(i, m);
                break;
            }
        }
        saveAll(list);
    }

    public synchronized void delete(long id) {
        List<Medication> list = loadAll();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == id) {
                list.remove(i);
                break;
            }
        }
        saveAll(list);
    }

    /**
     * 下一个待分配的 id。id 单调递增且永不复用，
     * 因此 1..nextId-1 即"曾经存在过的全部 id"，可用于清理历史遗留闹钟。
     */
    public synchronized long getNextId() {
        return sp.getLong(KEY_NEXT_ID, 1);
    }

    /** 某天（星期几）需要服用的药 */
    public List<Medication> medsForDay(int dayOfWeek) {
        List<Medication> result = new ArrayList<>();
        for (Medication m : loadAll()) {
            if (m.occursOn(dayOfWeek)) result.add(m);
        }
        return result;
    }
}
