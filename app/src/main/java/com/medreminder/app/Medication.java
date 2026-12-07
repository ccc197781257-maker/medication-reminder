package com.medreminder.app;

import java.util.ArrayList;
import java.util.List;

/**
 * 一条用药计划。
 * repeatMode: 0 = 每天；1 = 自定义星期几
 * weekdays: repeatMode==1 时有效，bit 0=周日 ... bit 6=周六
 */
public class Medication {
    public long id;
    public String name;
    public String dosage;
    public int hour;       // 0-23
    public int minute;     // 0-59
    public int repeatMode; // 0=每天, 1=自定义星期几
    public int weekdays;   // bitmask，bit0=周日
    public int color;      // 图标颜色索引 0-5（0蓝 1绿 2橙 3红 4紫 5青）
    public int shape;      // 图标形状 0=药片(圆片) 1=胶囊(长条)
    /** true = 这条药到点直接用全屏闹钟（占屏+响铃）；false = 走普通通知，超时才升级 */
    public boolean loud;

    public Medication() {}

    public Medication(long id, String name, String dosage, int hour, int minute, int repeatMode, int weekdays) {
        this.id = id;
        this.name = name;
        this.dosage = dosage;
        this.hour = hour;
        this.minute = minute;
        this.repeatMode = repeatMode;
        this.weekdays = weekdays;
        // 默认按药名 hash 分配颜色/形状，保证每个药稳定
        int h = Math.abs(name == null ? 0 : name.hashCode());
        this.color = h % 6;
        this.shape = (h / 6) % 2;
    }

    /** 图标资源 id：只按形状区分（0=药片 白圆片 / 1=胶囊 黑白长条） */
    public int pillIcon() {
        return (Math.abs(shape) % 2 == 1) ? R.drawable.cap_med : R.drawable.tab_med;
    }

    /** 某一天（星期几，0=周日..6=周六）是否要服用 */
    public boolean occursOn(int dayOfWeek) {
        if (repeatMode == 0) return true;
        return (weekdays & (1 << dayOfWeek)) != 0;
    }

    public String timeString() {
        return String.format(java.util.Locale.US, "%02d:%02d", hour, minute);
    }

    /** 星期几的位掩码转成中文描述，如"周一、三、五" */
    public String weekdayString() {
        if (repeatMode == 0) return "每天";
        String[] names = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        List<String> list = new ArrayList<>();
        for (int d = 0; d < 7; d++) {
            if ((weekdays & (1 << d)) != 0) list.add(names[d]);
        }
        if (list.isEmpty()) return "未设置";
        return android.text.TextUtils.join("、", list);
    }
}
