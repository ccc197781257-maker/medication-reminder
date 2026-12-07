package com.medreminder.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * 到点响铃服务。
 *
 * 为什么不用通知铃声：MIUI 会把它按下去 —— 通知照样出现在通知栏，
 * 但既不弹横幅也不出声（实测 sound=default、importance=4 仍然静音）。
 * 所以声音必须由 App 自己放：前台服务 + USAGE_ALARM，不经过通知系统。
 *
 * 触发来源：AlarmReceiver（setAlarmClock 的精确闹钟广播，系统给 FGS 启动豁免）。
 * 停止时机：用户点「已服用 / 稍后」，或 5 分钟超时。
 */
public class AlarmSoundService extends Service {

    public static final String ACTION_STOP = "com.medreminder.app.ACTION_STOP_SOUND";
    /** 本次响铃最长时长（毫秒）。测试入口用短值，正式提醒用默认 5 分钟。 */
    public static final String EXTRA_MAX_MS = "max_ms";
    private static final String CH = "alarm_sound";
    private static final int FGS_ID = 990001;
    private static final long MAX_RING_MS = 5 * 60 * 1000L;

    private MediaPlayer player;
    private Vibrator vibrator;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        try {
            startForeground(FGS_ID, buildNotification());
        } catch (Throwable ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (player == null) startSound();
        long max = MAX_RING_MS;
        if (intent != null) {
            long v = intent.getLongExtra(EXTRA_MAX_MS, MAX_RING_MS);
            if (v > 0) max = v;
        }
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(this::stopSelf, max);
        return START_NOT_STICKY;
    }

    private void startSound() {
        Uri uri = resolveAlarmUri();
        player = new MediaPlayer();
        try {
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            player.setDataSource(this, uri);
            player.setLooping(true);
            player.prepare();
            player.start();
        } catch (Throwable t) {
            android.util.Log.w("MedSound", "play failed: " + t);
            // 选的铃声读不到（文件被删、权限失效、URI 失效）→ 退回系统闹钟音，绝不静音
            try {
                player.reset();
                player.setDataSource(this, defaultAlarmUri());
                player.setLooping(true);
                player.prepare();
                player.start();
            } catch (Throwable t2) {
                android.util.Log.w("MedSound", "fallback failed: " + t2);
            }
        }
        try {
            vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                long[] pattern = {0, 700, 300, 700, 300, 700};
                if (Build.VERSION.SDK_INT >= 26) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                } else {
                    vibrator.vibrate(pattern, 0);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 用户选定的铃声；没选过就用系统闹钟音 */
    private Uri resolveAlarmUri() {
        String saved = new SettingsStore(this).getAlarmSoundUri();
        if (saved != null && !saved.isEmpty()) {
            try {
                Uri u = Uri.parse(saved);
                if (u != null) return u;
            } catch (Throwable ignored) {
            }
        }
        return defaultAlarmUri();
    }

    private Uri defaultAlarmUri() {
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        return uri;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel c = new NotificationChannel(
                    CH, "响铃中", NotificationManager.IMPORTANCE_LOW);
            c.setSound(null, null);
            c.enableVibration(false);
            c.setShowBadge(false);
            nm.createNotificationChannel(c);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 991,
                open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, AlarmSoundService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 992,
                stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_notif_pill)
                .setContentTitle("正在提醒服药")
                .setContentText("点「停止响铃」可立即关闭")
                .setOngoing(true)
                .setContentIntent(pi);
        try {
            b.addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                            this, android.R.drawable.ic_menu_close_clear_cancel),
                    "停止响铃", stopPi).build());
        } catch (Throwable ignored) {
        }
        return b.build();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try {
            if (player != null) {
                if (player.isPlaying()) player.stop();
                player.release();
            }
        } catch (Throwable ignored) {
        }
        player = null;
        try {
            if (vibrator != null) vibrator.cancel();
        } catch (Throwable ignored) {
        }
        try {
            stopForeground(true);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
