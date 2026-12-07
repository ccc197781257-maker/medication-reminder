package com.medreminder.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 通知管理器：到点发通知，带"已服用/稍后提醒"按钮。
 * 使用普通通知音量（锁屏/静音不强响）。
 */
public class Notifier {
    // 渠道统一由 ChannelSetup 管理：一次性清空旧渠道，再用全新 ID 重建。
    private static final String CHANNEL = ChannelSetup.CH_MAIN;

    /**
     * 是否声明「超级岛 / 焦点通知」参数。
     * 关掉的原因：声明之后系统把通知当焦点通知交给超级岛渲染，
     * 岛不渲染时通知栏也看不到（2.9 至 3.3 的根因）。
     */
    private static final boolean ENABLE_ISLAND = false;

    private final Context context;
    private final NotificationManager nm;

    public Notifier(Context context) {
        this.context = context;
        this.nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        createChannel();
    }

    private void createChannel() {
        // 全部交给 ChannelSetup：第一次运行时清空旧渠道，之后只做幂等的补充创建。
        ChannelSetup.ensure(context);
    }

    /** 发提醒通知 */
    public void notify(long medId, String name, String dosage) {
        notify(medId, name, dosage, -1, -1, false);
    }

    /** 发提醒通知（携带计划时间，供"稍后提醒"透传） */
    public void notify(long medId, String name, String dosage, int planHour, int planMinute) {
        notify(medId, name, dosage, planHour, planMinute, false);
    }

    /**
     * @param fullScreen 是否附带「全屏意图」。只有升格为全屏闹钟时才允许传 true。
     *                   普通提醒必须传 false —— 一旦附上，系统会在到点那一刻直接把界面拉起来，
     *                   那就变成"每条通知都全屏"，与既定规则不符。
     */
    public void notify(long medId, String name, String dosage,
                       int planHour, int planMinute, boolean fullScreen) {
        // 每次提醒换新 id 并清掉旧 id：同 id 更新在 Android 16 上只刷新内容、不响铃
        int notifId = rotateNotifId(medId);

        int takenCode = (int) (medId % 100000) + 1;
        int snoozeCode = (int) (medId % 100000) + 2;

        Intent takenIntent = new Intent(context, TakenReceiver.class);
        takenIntent.setAction("com.medreminder.app.ACTION_TAKEN_" + medId);
        takenIntent.putExtra("med_id", medId);
        takenIntent.putExtra("med_name", name);
        takenIntent.putExtra(AlarmScheduler.EXTRA_PLAN_HOUR, planHour);
        takenIntent.putExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, planMinute);
        PendingIntent takenPi = PendingIntent.getBroadcast(
                context, takenCode, takenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent snoozeIntent = new Intent(context, SnoozeReceiver.class);
        snoozeIntent.setAction("com.medreminder.app.ACTION_SNOOZE_" + medId);
        snoozeIntent.putExtra("med_id", medId);
        snoozeIntent.putExtra("med_name", name);
        snoozeIntent.putExtra("med_dosage", dosage);
        snoozeIntent.putExtra(AlarmScheduler.EXTRA_PLAN_HOUR, planHour);
        snoozeIntent.putExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, planMinute);
        PendingIntent snoozePi = PendingIntent.getBroadcast(
                context, snoozeCode, snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(context, CHANNEL);
        } else {
            b = new Notification.Builder(context);
        }

        String title = "该服药了";
        String text = name + (dosage != null && !dosage.isEmpty() ? " · " + dosage : "");

        // 用 Notification.Action 显式构建，确保按钮可用
        Notification.Action takenAction = new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(context, android.R.drawable.ic_menu_agenda),
                "已服用", takenPi).build();
        Notification.Action snoozeAction = new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(context, android.R.drawable.ic_menu_recent_history),
                "稍后提醒", snoozePi).build();

        b.setSmallIcon(R.drawable.ic_notif_pill)
                .setContentTitle(title)
                .setContentText(text)
                // 常驻（ongoing）是 18:24/18:44 两次无声的头号嫌疑：
                // 微信等能响铃的通知全部不是 ongoing，而我们的从 2.4.5 起一直标 ongoing。
                // MIUI 对常驻通知有独立的呈现/静默策略（系统里有专门的 ongoing 权限 app-op）。
                // 改回普通通知（可被划掉），换取声音链路与微信同构。
                // 常驻：不点「已服用」就一直在，也划不掉；
                // 岛上的胶囊因此不会自动收起 —— 恢复 2.4.5 的行为。
                .setOngoing(true)
                // 不再抑制重复提醒：每一轮重复都要重新响铃、重新抬岛。
                .setOnlyAlertOnce(false)
                .setPriority(Notification.PRIORITY_MAX)   // 最高优先级
                .setDefaults(Notification.DEFAULT_VIBRATE)
                // 不再在通知上指定声音：Android 8 起以渠道为准，
                // 通知级 setSound 只会制造"看着设了、实际没用"的假象。
                .setVibrate(new long[]{0, 500, 250, 500})
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                // 与微信同构：普通「提醒」类别，不再标成「闹钟」。
                .setCategory(Notification.CATEGORY_ALARM);

        // 超级岛参数（小米焦点通知）。
        // 实测结论：2.8.1 里完全没有这些参数，通知正常显示；
        // 2.9 起为「上岛」加了 miui.focus.param / pic_icon 之后，系统把通知标记成
        // 焦点通知（focusType=PARAMS）交给超级岛渲染，一旦岛那边不渲染，
        // 通知在通知栏里也不出现 —— 记录仍在系统里，但 seen=false、airtime=0。
        // 先关掉，回到 2.8 的普通通知；要重新上岛把这里改回 true 即可。
        if (ENABLE_ISLAND) {
            applyLiveUpdate(b, "服药提醒");
            applyMiuiFocus(b, title);
        }

        // 大图标：按该药的「形状 + 颜色」取对应图标，超级岛/锁屏会显示。
        // 彩色（largeIcon 是彩图）；即使超级岛只显示单色小图标，
        // smallIcon 仍用胶囊形状（见下方 setSmallIcon），至少区分胶囊/药片。
        try {
            Medication target = null;
            java.util.List<Medication> meds = new MedStore(context).loadAll();
            for (Medication mm : meds) {
                if (mm.id == medId) { target = mm; break; }
            }
            if (target != null) {
                b.setLargeIcon(android.graphics.BitmapFactory.decodeResource(
                        context.getResources(), target.pillIcon()));
            }
        } catch (Throwable ignored) {
        }

        if (Build.VERSION.SDK_INT >= 20) {
            b.addAction(takenAction).addAction(snoozeAction);
        } else {
            b.addAction(0, "已服用", takenPi).addAction(0, "稍后提醒", snoozePi);
        }

        // 点击通知打开 App
        Intent open = new Intent(context, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(
                context, (int) (medId % 100000) + 3, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.setContentIntent(openPi);

        // 全屏意图只在「已升格」时附带。普通提醒不附带，避免系统自作主张弹全屏。
        if (fullScreen) {
            try {
                Intent fs = new Intent(context, AlarmActivity.class);
                fs.putExtra(AlarmActivity.EXTRA_MED_ID, medId);
                fs.putExtra(AlarmActivity.EXTRA_MED_NAME, name);
                fs.putExtra(AlarmActivity.EXTRA_MED_DOSAGE, dosage);
                fs.putExtra(AlarmActivity.EXTRA_PLAN_HOUR, planHour);
                fs.putExtra(AlarmActivity.EXTRA_PLAN_MINUTE, planMinute);
                fs.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent fsPi = PendingIntent.getActivity(
                        context, (int) (medId % 100000) + 700, fs,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                b.setFullScreenIntent(fsPi, true);
            } catch (Throwable ignored) {
            }
        }

        try {
            // 发布。id 已在 rotateNotifId() 里轮换成「本次专用、且刚刚没被 cancel 过」的新 id，
            // 系统才会把它当成一条全新通知：响铃、横幅、抬岛全部重新走一遍。
            nm.notify(notifId, b.build());
            android.util.Log.i("MedNotif", "posted NEW id=" + notifId + " med=" + medId);
        } catch (Throwable t) {
            android.util.Log.w("MedNotif", "post failed id=" + notifId + " " + t);
            // 兜底：换一个完全没被碰过的 id 再发一次，宁可通知栏多一条，
            // 也绝不允许到点没声。
            try {
                nm.notify(notifId + 100000, b.build());
                android.util.Log.i("MedNotif", "posted FALLBACK id=" + (notifId + 100000));
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Android 16（HyperOS 3）的 Live Updates —— 也就是超级岛的官方入口。
     *
     * 实测本机通知记录里 `focusType=null`，而超级岛只认 focusType 非空的通知，
     * 所以无论重要性多高、类别写成什么，都不会抬岛。
     * 抬岛必须由 App 主动声明：setShortCriticalText（岛上那行短字）
     * + setRequestPromotedOngoing（声明这是一条「进行中」的可提升通知）。
     *
     * 项目 compileSdk 是 34，编译期没有这两个方法，故全部走反射；
     * 系统上不存在时静默跳过，不影响通知本身。
     */
    private static void applyLiveUpdate(Notification.Builder b, String criticalText) {
        try {
            Notification.Builder.class
                    .getMethod("setShortCriticalText", CharSequence.class)
                    .invoke(b, criticalText);
        } catch (Throwable ignored) {
        }
        try {
            Notification.Builder.class
                    .getMethod("setRequestPromotedOngoing", boolean.class)
                    .invoke(b, true);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 小米自己的焦点通知（超级岛）私有参数。作为 Live Updates 之外的兜底：
     * 系统解析到 miui.focus.param 就会把 focusType 置为焦点通知。
     * 格式不对时系统直接忽略该 extras，不会丢掉通知。
     */
    private static void applyMiuiFocus(Notification.Builder b, String ticker) {
        try {
            android.os.Bundle ex = new android.os.Bundle();
            String safe = (ticker == null ? "" : ticker).replace("\"", "");
            String json = "{\"param_v2\":{\"protocol\":1,\"enableFloat\":true,"
                    + "\"updatable\":true,\"ticker\":\"" + safe + "\"}}";
            ex.putString("miui.focus.param", json);
            ex.putString("miui.focus.pic_icon", "miui.focus.icon");
            b.addExtras(ex);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 2.9.9 期间用过的高位通知 id，仅用于清理残留。
     */
    private static final String PREFS_ID = "notif_ids";

    private int curNotifId(long medId) {
        return context.getSharedPreferences(PREFS_ID, Context.MODE_PRIVATE)
                .getInt("id_" + medId, 0);
    }

    private void saveNotifId(long medId, int id) {
        context.getSharedPreferences(PREFS_ID, Context.MODE_PRIVATE)
                .edit().putInt("id_" + medId, id).apply();
    }

    /**
     * 分配本次提醒的通知 id，并把该药此前用过的所有 id 全部清掉。
     *
     * 为什么必须每次换新 id：
     * Android 16 把「同一个 id 的 notify」视为状态刷新，不是新事件 ——
     * 通知会更新内容，但不响铃、不弹横幅、不抬岛。
     * 这正是改了时间却毫无动静的直接原因。
     * 换一个新 id，系统才当成一条新通知去响、去弹、去上岛。
     *
     * base 按 medId 分区间（medId*1000），序号 1..60 循环，
     * 每次发之前把这个区间的旧 id 全撤掉，界面上永远只有一条。
     */
    private int rotateNotifId(long medId) {
        int base = (int) (medId % 1000000) * 1000;
        int old = curNotifId(medId);

        // 必须先算出本次要用的新 id，再清除「其他」旧 id。
        // 绝不能连「即将发布的那个 id」一起 cancel ——
        // Android 16 把「先 cancel 再 notify 同一个 id」当作被取消之后的更新，
        // 声音会被吞掉。2.9.4 就是这么坏掉的，2.9.12 的旧写法又踩了同一个坑。
        int seq = 1;
        if (old > base && old < base + 60) seq = (old - base) + 1;
        int id = base + seq;

        for (int i = 1; i <= 60; i++) {
            int victim = base + i;
            if (victim == id) continue;   // 放过本次要用的那个
            try {
                nm.cancel(victim);
            } catch (Throwable ignored) {
            }
        }
        // 旧版本遗留的固定 id 也清掉（与 base+seq 不重叠，见 notifIdOf）
        try {
            nm.cancel(notifIdOf(medId));
        } catch (Throwable ignored) {
        }
        saveNotifId(medId, id);
        return id;
    }

    public void cancel(long medId) {
        int base = (int) (medId % 1000000) * 1000;
        try {
            nm.cancel(notifIdOf(medId));
        } catch (Throwable ignored) {
        }
        for (int i = 1; i <= 60; i++) {
            try {
                nm.cancel(base + i);
            } catch (Throwable ignored) {
            }
        }
        saveNotifId(medId, 0);
    }

    /**
     * 特殊日期前夜提醒。
     * 标题按用户要求写成「明天该喝 XXX 了」，正文说明是特殊用药日。
     * 走同一个 CHANNEL（IMPORTANCE_MAX），所以优先级与普通服药提醒完全一致。
     */
    public void notifySpecialReminder() {
        final int notifId = 909001;

        java.util.Calendar t = java.util.Calendar.getInstance();
        t.add(java.util.Calendar.DAY_OF_MONTH, 1);
        int dow0 = t.get(java.util.Calendar.DAY_OF_WEEK) - 1;   // 0=周日
        java.util.List<Medication> meds = new MedStore(context).medsForDay(dow0);
        java.util.Collections.sort(meds, (a, b) ->
                (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute));

        StringBuilder names = new StringBuilder();
        int show = Math.min(3, meds.size());
        for (int i = 0; i < show; i++) {
            if (i > 0) names.append("、");
            names.append(meds.get(i).name);
        }
        if (meds.size() > show) names.append(" 等 ").append(meds.size()).append(" 种");

        String title = meds.isEmpty()
                ? "明天该喝药了"
                : "明天该喝 " + names + " 了";

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(context, CHANNEL);
        } else {
            b = new Notification.Builder(context);
        }

        Intent open = new Intent(context, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(
                context, 909002, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        b.setSmallIcon(R.drawable.ic_notif_pill)
                .setContentTitle(title)
                .setContentText("特殊用药日 · 提前准备好")
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_MAX)
                .setDefaults(Notification.DEFAULT_VIBRATE | Notification.DEFAULT_SOUND)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(openPi);

        if (ENABLE_ISLAND) {
            applyLiveUpdate(b, "用药预告");
            applyMiuiFocus(b, "明天该喝药了");
        }
        try {
            nm.notify(notifId, b.build());
        } catch (SecurityException ignored) {
        }
    }

    /** 通知 id 统一算法，保证 notify 与 cancel 严格对应 */
    private static int notifIdOf(long medId) {
        return (int) (medId % Integer.MAX_VALUE);
    }
}
