package com.medreminder.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 闹钟调度器：为每条用药计划安排到点提醒。
 * 使用 setAlarmClock —— 与系统时钟 App 的闹钟同级，优先级最高、Doze 不延迟。
 */
public class AlarmScheduler {
    public static final String EXTRA_MED_ID = "med_id";
    public static final String EXTRA_MED_NAME = "med_name";
    public static final String EXTRA_MED_DOSAGE = "med_dosage";
    /** 该次提醒对应的计划时间（历史记录以计划时间为键，供触发时校验是否已服用） */
    public static final String EXTRA_PLAN_HOUR = "plan_hour";
    public static final String EXTRA_PLAN_MINUTE = "plan_minute";

    /** 稍后提醒的 requestCode 独立偏移（与 SnoozeReceiver 保持一致） */
    private static final int SNOOZE_OFFSET = 900000;

    /**
     * 「本轮重复提醒」的 requestCode 偏移。
     * 必须与正常提醒（medId*1000）分开：同一个 PendingIntent 会互相覆盖，
     * 一旦共用，排重复提醒就会把明天的正常提醒冲掉，
     * 而且「关闭响铃」也无法只取消这一轮。
     */
    public static final int REPEAT_OFFSET = 700000;

    /**
     * 已排过闹钟的用药 id 登记簿。
     *
     * 存在的意义：删除药品时它已经从存储里消失，无法再从 MedStore 反推出它的 id，
     * 也就无法撤销它的闹钟 —— 这正是"删掉的药到点还提醒、并且一直重复提醒"的根因。
     * 登记簿保留"曾经排过"的 id，删除时才能精确撤销。
     */
    private static final String PREFS_REG = "alarm_registry";
    private static final String KEY_IDS = "scheduled_ids";
    private static final String KEY_SWEPT = "legacy_swept";

    private final Context context;
    private final AlarmManager alarmManager;
    private final SharedPreferences sp;

    public AlarmScheduler(Context context) {
        this.context = context;
        this.alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        this.sp = context.getSharedPreferences(PREFS_REG, Context.MODE_PRIVATE);
    }

    /** 安排所有药的下一次提醒 */
    public void scheduleAll() {
        cancelAll();
        List<Medication> all = new MedStore(context).loadAll();
        for (Medication m : all) {
            scheduleNext(m);
        }
        // 特殊日期前夜提醒是独立的一条，跟着一起重排
        scheduleSpecialReminder();
    }

    /** 安排某条药的下一次提醒 */
    public void scheduleNext(Medication m) {
        long triggerAt = nextTriggerTime(m);
        if (triggerAt <= 0) return; // 没有未来时间（如每周但本周已过，会自动在下个周期）
        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.putExtra(EXTRA_MED_ID, m.id);
        intent.putExtra(EXTRA_MED_NAME, m.name);
        intent.putExtra(EXTRA_MED_DOSAGE, m.dosage);
        intent.putExtra(EXTRA_PLAN_HOUR, m.hour);
        intent.putExtra(EXTRA_PLAN_MINUTE, m.minute);
        int requestCode = (int) (m.id * 1000);
        PendingIntent pi = PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        // 闹钟级排程：与系统时钟 App 的闹钟同级
        scheduleAlarmClock(triggerAt, pi, requestCode);
        register(m.id);
    }

    /**
     * 用「闹钟级」API 排程。
     *
     * setAlarmClock 与系统时钟 App 的闹钟同级 —— 优先级最高：
     *  · 省电(Doze)状态下不会被延迟
     *  · 状态栏会显示闹钟图标，用户一眼能看到还有提醒排着
     *  · 比 setExactAndAllowWhileIdle 更不容易被系统"优化"掉
     *
     * 若系统不允许精准闹钟，退回 setAndAllowWhileIdle（尽力而为）。
     */
    public void scheduleAlarmClock(long triggerAt, PendingIntent operation, int requestCode) {
        AlarmManager am = alarmManager;
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                Intent show = new Intent(context, MainActivity.class);
                show.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                PendingIntent showPi = PendingIntent.getActivity(
                        context, requestCode + 500000, show,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(triggerAt, showPi), operation);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation);
        }
    }

    /**
     * 服药后调用：不单纯取消闹钟，而是把该药的**下一次（通常是明天）**提醒排上。
     * 原来的实现直接 cancel，导致"今天吃了，明天就不会提醒"——这是漏提醒的根因之一。
     */
    public void rescheduleAfterTaken(long medId) {
        // 已经服用过了：先把本轮的重复提醒掐掉，否则「已服用」之后 10 分钟还会再响一次
        cancelRepeat(medId);
        for (Medication m : new MedStore(context).loadAll()) {
            if (m.id == medId) {
                scheduleNext(m);
                return;
            }
        }
        cancel(medId);
    }

    /** 计算某条药下一次触发的时间（毫秒时间戳），返回 0 表示今天之后无（理论上不会） */
    private long nextTriggerTime(Medication m) {
        Calendar now = Calendar.getInstance();
        Calendar target = (Calendar) now.clone();
        target.set(Calendar.HOUR_OF_DAY, m.hour);
        target.set(Calendar.MINUTE, m.minute);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);

        if (m.repeatMode == 0) {
            // 每天：如果今天时间已过，则明天
            if (target.getTimeInMillis() <= now.getTimeInMillis()) {
                target.add(Calendar.DAY_OF_MONTH, 1);
            }
            return target.getTimeInMillis();
        } else {
            // 自定义星期几：找最近一个匹配的星期几
            for (int i = 0; i < 7; i++) {
                Calendar c = (Calendar) now.clone();
                c.add(Calendar.DAY_OF_MONTH, i);
                c.set(Calendar.HOUR_OF_DAY, m.hour);
                c.set(Calendar.MINUTE, m.minute);
                c.set(Calendar.SECOND, 0);
                c.set(Calendar.MILLISECOND, 0);
                int dow = c.get(Calendar.DAY_OF_WEEK); // 1=周日..7=周六
                int bit = dow - 1;
                if ((m.weekdays & (1 << bit)) != 0 && c.getTimeInMillis() > now.getTimeInMillis()) {
                    return c.getTimeInMillis();
                }
            }
            return 0;
        }
    }

    // ================= 特殊日期前夜提醒 =================

    /** 前夜提醒的 requestCode，独立区间，不与药 id 冲突 */
    private static final int SPECIAL_REQ = 880001;

    /** 安排「特殊标记星期前一晚」的提醒；关闭时只撤销，不排 */
    public void scheduleSpecialReminder() {
        cancelRequestCode(SPECIAL_REQ);
        SettingsStore s = new SettingsStore(context);
        if (!s.isSpecialReminderOn()) return;
        long at = nextSpecialEveMillis(s.getSpecialReminderHour(), s.getSpecialReminderMinute());
        if (at <= 0) return;
        Intent intent = new Intent(context, SpecialReminderReceiver.class);
        intent.putExtra("eve_at", at);
        PendingIntent pi = PendingIntent.getBroadcast(context, SPECIAL_REQ, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        scheduleAlarmClock(at, pi, SPECIAL_REQ);
    }

    /**
     * 下一次「特殊日前夜」的时间戳。
     * 从今天起找最近一个「次日属于特殊标记星期」的晚上 H:M。
     * 返回 0 表示排不出来（没设特殊星期 / 八天内没有匹配）。
     */
    private long nextSpecialEveMillis(int hour, int minute) {
        Set<String> special = new SettingsStore(context).getSpecialDows();
        if (special == null || special.isEmpty()) return 0;
        Calendar now = Calendar.getInstance();
        for (int i = 0; i < 8; i++) {
            Calendar eve = (Calendar) now.clone();
            eve.add(Calendar.DAY_OF_MONTH, i);
            Calendar nextDay = (Calendar) eve.clone();
            nextDay.add(Calendar.DAY_OF_MONTH, 1);
            int dow0 = nextDay.get(Calendar.DAY_OF_WEEK) - 1;   // 0=周日
            int plain = (dow0 == 0) ? 7 : dow0;                 // 1=周一 … 7=周日
            if (!special.contains(String.valueOf(plain))) continue;
            eve.set(Calendar.HOUR_OF_DAY, hour);
            eve.set(Calendar.MINUTE, minute);
            eve.set(Calendar.SECOND, 0);
            eve.set(Calendar.MILLISECOND, 0);
            if (eve.getTimeInMillis() > now.getTimeInMillis()) return eve.getTimeInMillis();
        }
        return 0;
    }

    /** 撤销前夜提醒 */
    public void cancelSpecialReminder() {
        cancelRequestCode(SPECIAL_REQ);
    }

    /**
     * 取消某条药的全部提醒：正常提醒 + 稍后提醒两条链路。
     * 用 FLAG_NO_CREATE 查询，PendingIntent 不存在时不做任何事，
     * 这样对已被删除、从未排过闹钟的 id 调用也完全安全。
     */
    public void cancel(long medId) {
        cancelRequestCode((int) (medId * 1000));
        cancelRequestCode((int) (medId % 100000) + SNOOZE_OFFSET);
        cancelRequestCode((int) (medId % 100000) + REPEAT_OFFSET);
    }

    /**
     * 只取消「本轮重复提醒」，不动正常到点提醒、不动稍后提醒。
     * 全屏界面点「关闭响铃」时调用：这一轮就彻底安静了，
     * 但明天的正常提醒、以及通知栏里那条提醒都原样保留。
     */
    public void cancelRepeat(long medId) {
        cancelRequestCode((int) (medId % 100000) + REPEAT_OFFSET);
    }

    private void cancelRequestCode(int requestCode) {
        try {
            Intent intent = new Intent(context, AlarmReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context, requestCode, intent,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (pi != null) {
                alarmManager.cancel(pi);
                pi.cancel();
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 取消所有提醒。
     *
     * 关键修正：目标集合不能只取"当前还存在的药"。
     * 已删除的药不在 MedStore 里，旧实现因此永远撤销不掉它的闹钟，
     * 造成"删了还提醒、并且无限重复提醒"。
     * 现在的目标集合 = 登记簿(曾经排过) ∪ 当前所有药 ∪ 升级后一次性历史清理。
     */
    public void cancelAll() {
        Set<Long> targets = new LinkedHashSet<>(loadRegistry());
        for (Medication m : new MedStore(context).loadAll()) {
            targets.add(m.id);
        }
        targets.addAll(legacySweep());
        for (Long id : targets) {
            cancel(id);
        }
        // 清空登记簿，随后重排时会逐条重新登记
        sp.edit().putString(KEY_IDS, "").apply();
    }

    /**
     * 一次性历史清理：旧版本删除药品时没有撤销闹钟，这些"幽灵闹钟"的 id
     * 未被登记过。MedStore 的 id 单调递增且永不复用，
     * 因此 1..nextId-1 覆盖所有曾经存在过的 id。
     * 只在升级后第一次运行时执行一次，之后依赖登记簿精确撤销。
     */
    private Set<Long> legacySweep() {
        Set<Long> ids = new HashSet<>();
        if (sp.getBoolean(KEY_SWEPT, false)) return ids;
        long nextId = new MedStore(context).getNextId();
        long upper = Math.min(nextId, 2000); // 上限保护，防止异常值导致长时间遍历
        for (long i = 1; i < upper; i++) {
            ids.add(i);
        }
        sp.edit().putBoolean(KEY_SWEPT, true).apply();
        return ids;
    }

    private void register(long medId) {
        Set<Long> ids = loadRegistry();
        if (ids.add(medId)) {
            saveRegistry(ids);
        }
    }

    private Set<Long> loadRegistry() {
        Set<Long> ids = new HashSet<>();
        String raw = sp.getString(KEY_IDS, "");
        if (raw == null || raw.isEmpty()) return ids;
        for (String s : raw.split(",")) {
            try {
                ids.add(Long.parseLong(s.trim()));
            } catch (NumberFormatException ignored) {}
        }
        return ids;
    }

    private void saveRegistry(Set<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        sp.edit().putString(KEY_IDS, sb.toString()).apply();
    }
}
