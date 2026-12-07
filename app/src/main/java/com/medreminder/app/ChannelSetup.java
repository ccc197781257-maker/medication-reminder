package com.medreminder.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.os.Build;
import android.provider.Settings;

/**
 * 通知渠道的一次性重建。
 *
 * 背景（已确认）：Android 的渠道创建后参数不可变，MIUI 还会按旧配置恢复；
 * 2.9.x 起反复在旧渠道上改重要性/铃声，系统一律忽略，于是 v3/v4/v5 都带着错误设置活着。
 * 2.8.1 能用，恰恰是因为它没有新建渠道 —— 一直用 1.0 首次创建的那条 medication_reminder。
 *
 * 做法：把除「响铃中」以外的渠道全部删除，再用从未出现过的 ID 重新建一条，
 * 配置按 2.8 时期的写法（系统默认通知音 + 通知流 USAGE_NOTIFICATION + 高重要性）。
 * 「响铃中」(alarm_sound) 是全屏响铃用的前台服务渠道，保留不动。
 */
public class ChannelSetup {

    /** 服药提醒（普通通知） */
    public static final String CH_MAIN = "med_v6_main";
    /** 操作反馈（已服用 / 已稍后） */
    public static final String CH_FEEDBACK = "med_v6_feedback";
    /** 响铃中的前台服务渠道 —— 全屏响铃依赖它，不清理 */
    public static final String CH_RINGING = "alarm_sound";

    private static final String PREF = "channel_setup";
    private static final String KEY_REBUILT = "rebuilt_v6";

    /** 历史遗留渠道，显式再删一遍（含已删除的墓碑） */
    private static final String[] LEGACY = {
            "medication_reminder",
            "medication_alarm",
            "medication_feedback",
            "med_reminder_v3",
            "med_reminder_v4",
            "med_reminder_v5",
    };

    public static void ensure(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        boolean rebuilt = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getBoolean(KEY_REBUILT, false);

        if (!rebuilt) {
            // 先全清：遍历现有渠道，除「响铃中」外一律删除
            for (NotificationChannel c : nm.getNotificationChannels()) {
                if (CH_RINGING.equals(c.getId())) continue;
                try {
                    nm.deleteNotificationChannel(c.getId());
                } catch (Throwable ignored) {
                }
            }
            // 再按名单补删，确保墓碑也走一遍
            for (String id : LEGACY) {
                try {
                    nm.deleteNotificationChannel(id);
                } catch (Throwable ignored) {
                }
            }
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_REBUILT, true).apply();
        }

        createMain(nm);
        createFeedback(nm);
    }

    private static void createMain(NotificationManager nm) {
        if (nm.getNotificationChannel(CH_MAIN) != null) return;
        NotificationChannel c = new NotificationChannel(
                CH_MAIN, "服药提醒", NotificationManager.IMPORTANCE_HIGH);
        c.setDescription("到点服药提醒");
        c.enableVibration(true);
        c.setVibrationPattern(new long[]{0, 500, 250, 500});
        // 关键：走「通知流」，与 2.8 之前一致。
        // 之前用的 USAGE_ALARM 会被系统归成"应用播放闹钟音频"，撞上后台播放限制。
        c.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
        c.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        c.setShowBadge(true);
        nm.createNotificationChannel(c);
    }

    private static void createFeedback(NotificationManager nm) {
        if (nm.getNotificationChannel(CH_FEEDBACK) != null) return;
        NotificationChannel c = new NotificationChannel(
                CH_FEEDBACK, "操作反馈", NotificationManager.IMPORTANCE_LOW);
        c.setSound(null, null);
        c.enableVibration(false);
        c.setShowBadge(false);
        nm.createNotificationChannel(c);
    }
}
