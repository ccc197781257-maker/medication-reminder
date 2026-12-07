package com.medreminder.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 已服用：用户点了通知上的"已服用"或小部件上的按钮。
 * 记录历史、取消通知和重复提醒，并发反馈通知。
 */
public class TakenReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        long medId = intent.getLongExtra("med_id", -1);
        if (medId < 0) return;

        // 用户已处理，立即停掉响铃服务
        try {
            context.stopService(new Intent(context, AlarmSoundService.class));
        } catch (Throwable ignored) {
        }

        java.util.Calendar now = java.util.Calendar.getInstance();
        HistoryStore hs = new HistoryStore(context);

        // 历史记录必须以"计划时间"为键，否则界面按计划时间查询会查不到。
        // 使用当前时分记录会导致：通知点"已服用"后，首页仍显示未服用。
        int planHour = intent.getIntExtra(AlarmScheduler.EXTRA_PLAN_HOUR, -1);
        int planMinute = intent.getIntExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, -1);
        if (planHour < 0 || planMinute < 0) {
            for (Medication m : new MedStore(context).loadAll()) {
                if (m.id == medId) {
                    planHour = m.hour;
                    planMinute = m.minute;
                    break;
                }
            }
        }
        if (planHour < 0) {
            // 兜底：确实找不到计划，再用当前时间
            planHour = now.get(java.util.Calendar.HOUR_OF_DAY);
            planMinute = now.get(java.util.Calendar.MINUTE);
        }

        hs.markTaken(medId,
                now.get(java.util.Calendar.YEAR),
                now.get(java.util.Calendar.MONTH) + 1,
                now.get(java.util.Calendar.DAY_OF_MONTH),
                planHour, planMinute);

        // 取消通知
        new Notifier(context).cancel(medId);

        // 停止重复提醒，并排上该药**下一次（明天）**的提醒
        new AlarmScheduler(context).rescheduleAfterTaken(medId);

        // 刷新小部件
        WidgetUpdater.updateAll(context);

        // 通知已打开的界面（首页）重新读取数据，保证实时刷新
        try {
            context.sendBroadcast(new Intent(TodayFragment.ACTION_DATA_CHANGED)
                    .setPackage(context.getPackageName()));
        } catch (Throwable ignored) {}

        // 反馈：超级岛左侧显示药名，右侧显示「已记录」
        notifyFeedback(context, resolveMedName(context, medId, intent));
    }

    /** 取药名：优先 intent 透传，其次查存储，都没有才用兜底文案 */
    private String resolveMedName(Context context, long medId, Intent intent) {
        String n = intent.getStringExtra("med_name");
        if (n != null && !n.isEmpty()) return n;
        for (Medication m : new MedStore(context).loadAll()) {
            if (m.id == medId) return m.name;
        }
        return "服药提醒";
    }

    private void notifyFeedback(Context context, String name) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        String ch = "medication_feedback";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(ch, "操作反馈", NotificationManager.IMPORTANCE_LOW);
            c.setSound(null, null);
            nm.createNotificationChannel(c);
        }
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(context, ch);
        } else {
            b = new Notification.Builder(context);
        }
        // 反馈通知也用自家的胶囊图标，避免系统铃铛图标一闪而过
        b.setSmallIcon(R.drawable.ic_notif_pill)
                .setContentTitle(name)
                .setContentText("已记录")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setTimeoutAfter(3000);
        try {
            nm.notify(200001, b.build());
        } catch (SecurityException ignored) {}
    }
}
