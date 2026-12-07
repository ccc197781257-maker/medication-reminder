package com.medreminder.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 稍后提醒：用户点了通知上的"稍后提醒"。
 * 间隔后重新触发提醒，并发一条"已稍后提醒"的反馈通知。
 */
public class SnoozeReceiver extends BroadcastReceiver {

    private static final String FEEDBACK_CHANNEL = ChannelSetup.CH_FEEDBACK;

    @Override
    public void onReceive(Context context, Intent intent) {
        // 用户已处理，立即停掉响铃服务
        try {
            context.stopService(new Intent(context, AlarmSoundService.class));
        } catch (Throwable ignored) {
        }
        long medId = intent.getLongExtra("med_id", -1);
        String name = intent.getStringExtra("med_name");
        String dosage = intent.getStringExtra("med_dosage");
        int planHour = intent.getIntExtra(AlarmScheduler.EXTRA_PLAN_HOUR, -1);
        int planMinute = intent.getIntExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, -1);
        if (medId < 0) return;

        // 药品已删除时，通知上的"稍后提醒"不应再排下一次闹钟，
        // 否则会凭空续上一条已被删除的提醒链路。
        boolean exists = false;
        for (Medication m : new MedStore(context).loadAll()) {
            if (m.id == medId) {
                exists = true;
                break;
            }
        }
        if (!exists) {
            android.util.Log.i("MedAlarm", "snooze ignored: medication removed id=" + medId);
            new Notifier(context).cancel(medId);
            new AlarmScheduler(context).cancel(medId);
            return;
        }

        int interval = new SettingsStore(context).getSnoozeMinutes();
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);

        // 先掐掉本轮的重复提醒：用户已经选择「稍后」，不该再按原节奏响一次
        new AlarmScheduler(context).cancelRepeat(medId);

        // 撤销当前这条提醒通知：到点会重新弹出，避免新旧两条并存
        new Notifier(context).cancel(medId);

        Intent again = new Intent(context, AlarmReceiver.class);
        again.putExtra(AlarmScheduler.EXTRA_MED_ID, medId);
        again.putExtra(AlarmScheduler.EXTRA_MED_NAME, name);
        again.putExtra(AlarmScheduler.EXTRA_MED_DOSAGE, dosage);
        again.putExtra(AlarmScheduler.EXTRA_PLAN_HOUR, planHour);
        again.putExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, planMinute);
        // 独立 requestCode 空间，避免和正常提醒闹钟（medId*1000）冲突
        PendingIntent pi = PendingIntent.getBroadcast(
                context, (int) (medId % 100000) + 900000, again,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long triggerAt = System.currentTimeMillis() + interval * 60_000L;
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        }

        // 反馈：发一条短暂通知提示已稍后
        notifyFeedback(context, name, interval);
    }

    private void notifyFeedback(Context context, String name, int interval) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(
                    FEEDBACK_CHANNEL, "操作反馈", NotificationManager.IMPORTANCE_LOW);
            c.setSound(null, null);
            nm.createNotificationChannel(c);
        }
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(context, FEEDBACK_CHANNEL);
        } else {
            b = new Notification.Builder(context);
        }
        // 反馈通知也用自家的胶囊图标，避免系统铃铛图标一闪而过
        b.setSmallIcon(com.medreminder.app.R.drawable.ic_notif_pill)
                .setContentTitle(name != null && !name.isEmpty() ? name : "服药提醒")
                .setContentText("已稍后 " + interval + " 分钟")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setTimeoutAfter(4000);
        try {
            nm.notify(200000, b.build());
        } catch (SecurityException ignored) {}
    }
}
