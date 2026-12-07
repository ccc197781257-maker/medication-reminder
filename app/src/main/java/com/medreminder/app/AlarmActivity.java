package com.medreminder.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 到点全屏提醒。
 *
 * 配色规则：不用蓝、不用绿。整屏纯黑 + 白字 + 灰阶层次。
 * 主按钮白底黑字，次按钮深灰描边，关闭按钮只用文字。
 * 三个按钮同宽、同高、同圆角。
 */
public class AlarmActivity extends Activity {

    public static final String EXTRA_MED_ID = "med_id";
    public static final String EXTRA_MED_NAME = "med_name";
    public static final String EXTRA_MED_DOSAGE = "med_dosage";
    public static final String EXTRA_PLAN_HOUR = "plan_hour";
    public static final String EXTRA_PLAN_MINUTE = "plan_minute";

    private static final long MAX_RING_MS = 5 * 60 * 1000L;

    /** 界面出现后延迟多久开始响：让人先看清是什么提醒 */
    private static final long RING_DELAY_MS = 2500L;

    // 纯灰阶色板
    private static final int BG = 0xFF0A0A0B;
    private static final int TEXT_MAIN = 0xFFF5F5F7;
    private static final int TEXT_SUB = 0xFF8E8E93;
    private static final int TEXT_FAINT = 0xFF7C7C82;
    private static final int BTN_PRIMARY_BG = 0xFFF5F5F7;
    private static final int BTN_PRIMARY_TX = 0xFF0A0A0B;
    private static final int BTN_OUTLINE = 0xFF33333A;
    private static final int BTN_SECONDARY_BG = 0xFF161619;

    private MediaPlayer player;
    private Vibrator vibrator;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);

        // 状态栏与背景同色（原来会露出主题的蓝色）
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);

        long medId = getIntent().getLongExtra(EXTRA_MED_ID, -1);
        String name = getIntent().getStringExtra(EXTRA_MED_NAME);
        String dosage = getIntent().getStringExtra(EXTRA_MED_DOSAGE);
        int planHour = getIntent().getIntExtra(EXTRA_PLAN_HOUR, -1);
        int planMinute = getIntent().getIntExtra(EXTRA_PLAN_MINUTE, -1);
        if (name == null || name.isEmpty()) name = "服药提醒";

        buildUi(medId, name, dosage, planHour, planMinute);

        // 先停掉后台响铃服务，否则它已经在响，界面这边延迟也没用（两个声音会叠在一起）
        try {
            stopService(new Intent(this, AlarmSoundService.class));
        } catch (Throwable ignored) {
        }

        // 让界面先出现再响：延迟 2.5 秒
        handler.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            startAlarm();
        }, RING_DELAY_MS);

        // 进入动画：淡入 + 轻微放大。
        // 桌面图标点开那一下的"展开"由系统桌面绘制，App 改不了；这里接管展开之后的部分。
        overridePendingTransition(R.anim.alarm_in, 0);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, R.anim.alarm_out);
    }

    private void buildUi(final long medId, final String name, final String dosage,
                         final int planHour, final int planMinute) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        // 顶部贴着状态栏下缘 + 10dp：原来写死 56dp，字和叉号偏下
        root.setPadding(dp(28), statusBarHeight() + dp(10), dp(28), dp(30));

        // 顶部：左标题、右关闭。关闭不占底部按钮位——那块最容易误触
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(this);
        label.setText("服 药 提 醒");
        label.setTextSize(12);
        label.setLetterSpacing(0.26f);
        label.setTextColor(TEXT_SUB);
        top.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeX = new TextView(this);
        closeX.setText("✕");
        closeX.setTextSize(15);
        closeX.setTextColor(0xFF9A9AA0);
        closeX.setGravity(Gravity.CENTER);
        GradientDrawable xbg = new GradientDrawable();
        xbg.setColor(0x0BFFFFFF);
        xbg.setCornerRadius(dp(16));
        // 视觉直径 32dp，点击热区 44dp —— HIG 要求最小点击目标 44×44
        closeX.setBackground(new android.graphics.drawable.InsetDrawable(
                xbg, dp(6), dp(6), dp(6), dp(6)));
        closeX.setOnClickListener(v -> withFeedback(v, () -> closeRinging(medId)));
        top.addView(closeX, new LinearLayout.LayoutParams(dp(44), dp(44)));

        root.addView(top);

        // 计划时间：整屏最醒目的东西
        TextView time = new TextView(this);
        time.setText(planHour >= 0
                ? String.format(java.util.Locale.US, "%02d:%02d", planHour, planMinute)
                : "现在");
        time.setTextSize(94);
        time.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        time.setTextColor(TEXT_MAIN);
        time.setGravity(Gravity.CENTER);
        time.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(56);
        root.addView(time, tlp);

        TextView tlabel = new TextView(this);
        tlabel.setText("计 划 时 间");
        tlabel.setTextSize(11);
        tlabel.setLetterSpacing(0.18f);
        tlabel.setTextColor(TEXT_SUB);
        tlabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tllp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tllp.topMargin = dp(10);
        root.addView(tlabel, tllp);

        TextView nameView = new TextView(this);
        nameView.setText(name);
        nameView.setTextSize(30);
        nameView.setTypeface(Typeface.DEFAULT_BOLD);
        nameView.setTextColor(TEXT_MAIN);
        nameView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(32);
        root.addView(nameView, nlp);

        if (dosage != null && !dosage.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText("剂量 " + dosage);
            sub.setTextSize(13.5f);
            sub.setTextColor(TEXT_SUB);
            sub.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(8);
            root.addView(sub, slp);
        }

        // 超时：从计划时间算起，点多少次「稍后」都接着累计
        int overdue = overdueMinutes(planHour, planMinute);
        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = dp(18);

        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(0xFFFF9F0A);
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(5), dp(5));
        dlp.setMarginEnd(dp(7));
        status.addView(dot, dlp);

        TextView statusText = new TextView(this);
        statusText.setText(overdue > 0 ? ("已超时 " + overdue + " 分钟") : "已到服药时间");
        statusText.setTextSize(12.5f);
        statusText.setTextColor(0xFFFF9F0A);
        status.addView(statusText);
        root.addView(status, stlp);

        // 呼吸提示：还在等，不是一行死文字
        android.animation.ObjectAnimator breathe = android.animation.ObjectAnimator
                .ofFloat(dot, "alpha", 0.35f, 1f);
        breathe.setDuration(850);
        breathe.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        breathe.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        breathe.start();

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(spacer);

        Button taken = makeButton("已服用", BTN_PRIMARY_BG, BTN_PRIMARY_TX, false, true);
        root.addView(taken, buttonParams(0));
        taken.setOnClickListener(v -> withFeedback(v, () -> {
            Intent i = new Intent(this, TakenReceiver.class);
            i.setAction("com.medreminder.app.ACTION_TAKEN_" + medId);
            i.putExtra("med_id", medId);
            i.putExtra("med_name", name);
            i.putExtra(AlarmScheduler.EXTRA_PLAN_HOUR, planHour);
            i.putExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, planMinute);
            sendBroadcast(i);
            cancelOwnNotification(medId);
            finish();
        }));

        int snoozeMin = new SettingsStore(this).getSnoozeMinutes();
        Button snooze = makeButton("稍后 " + snoozeMin + " 分钟", BTN_SECONDARY_BG, TEXT_MAIN, true, false);
        root.addView(snooze, buttonParams(12));
        snooze.setOnClickListener(v -> withFeedback(v, () -> {
            Intent i = new Intent(this, SnoozeReceiver.class);
            i.setAction("com.medreminder.app.ACTION_SNOOZE_" + medId);
            i.putExtra("med_id", medId);
            i.putExtra("med_name", name);
            i.putExtra("med_dosage", dosage);
            i.putExtra(AlarmScheduler.EXTRA_PLAN_HOUR, planHour);
            i.putExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, planMinute);
            sendBroadcast(i);
            cancelOwnNotification(medId);
            finish();
        }));

        // 每天重复的药才写"明天几点"；自定义星期的不写，免得给错信息
        Medication med = null;
        for (Medication x : new MedStore(this).loadAll()) {
            if (x.id == medId) {
                med = x;
                break;
            }
        }
        if (med != null && med.repeatMode == 0 && planHour >= 0) {
            TextView next = new TextView(this);
            next.setText(String.format(java.util.Locale.US,
                    "明天 %02d:%02d 再次提醒", planHour, planMinute));
            next.setTextSize(12f);
            next.setTextColor(0xFF8E8E93);
            next.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nxt = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nxt.topMargin = dp(16);
            root.addView(next, nxt);
        }

        setContentView(root);

        // 内容依次上浮：顶部标识 → 时间 → 药名 → 状态 → 按钮
        for (int i = 0; i < root.getChildCount(); i++) {
            View v = root.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(16));
            v.animate().alpha(1f).translationY(0f)
                    .setStartDelay(40L * i)
                    .setDuration(340)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f))
                    .start();
        }
    }

    /** 状态栏高度，用于把顶部内容贴上去，避免写死数值在不同机型上偏下或压住 */
    private int statusBarHeight() {
        try {
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {
        }
        return dp(28);
    }

    /**
     * 点击反馈：按钮先压下去再走，让人确认自己点到了。
     * 原来点完立即 finish，界面瞬间消失，感觉像误触或没反应。
     */
    private void withFeedback(View v, Runnable action) {
        v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80)
                .withEndAction(() -> v.postDelayed(action, 90))
                .start();
    }

    /** 该提醒已超时多少分钟：从计划时间算，点「稍后」不会重置 */
    private int overdueMinutes(int planHour, int planMinute) {
        if (planHour < 0) return 0;
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar plan = java.util.Calendar.getInstance();
        plan.set(java.util.Calendar.HOUR_OF_DAY, planHour);
        plan.set(java.util.Calendar.MINUTE, planMinute);
        plan.set(java.util.Calendar.SECOND, 0);
        long diff = (now.getTimeInMillis() - plan.getTimeInMillis()) / 60000L;
        return (int) Math.max(0, diff);
    }

    /** 「关闭响铃」：本轮彻底安静，不动通知、不动明天的正常提醒 */
    private void closeRinging(long medId) {
        try {
            stopService(new Intent(this, AlarmSoundService.class));
        } catch (Throwable ignored) {
        }
        try {
            new AlarmScheduler(this).cancelRepeat(medId);
        } catch (Throwable ignored) {
        }
        finish();
    }

    private LinearLayout.LayoutParams buttonParams(int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(60));
        lp.topMargin = dp(topMargin);
        return lp;
    }

    private Button makeButton(String text, int bg, int textColor, boolean outline, boolean bold) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(18);
        b.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        b.setTextColor(textColor);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setElevation(0f);
        b.setPadding(0, 0, 0, 0);

        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(30));
        if (outline) {
            g.setStroke(dp(1), BTN_OUTLINE);
        }
        b.setBackground(g);
        return b;
    }

    private void cancelOwnNotification(long medId) {
        try {
            new Notifier(this).cancel(medId);
        } catch (Throwable ignored) {
        }
    }

    /** 用户选定的铃声；没选过就用系统闹钟音。与 AlarmSoundService 保持一致 */
    private Uri resolveAlarmUri() {
        String saved = new SettingsStore(this).getAlarmSoundUri();
        if (saved != null && !saved.isEmpty()) {
            try {
                Uri u = Uri.parse(saved);
                if (u != null) return u;
            } catch (Throwable ignored) {
            }
        }
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        return uri;
    }

    private void startAlarm() {
        try {
            Uri uri = resolveAlarmUri();
            if (uri != null) {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                player.setDataSource(this, uri);
                player.setLooping(true);
                player.prepare();
                player.start();
            }
        } catch (Throwable t) {
            android.util.Log.w("MedAlarm", "startAlarm sound failed: " + t);
        }

        try {
            vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                long[] pattern = {0, 600, 300, 600, 300, 600};
                if (Build.VERSION.SDK_INT >= 26) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                } else {
                    vibrator.vibrate(pattern, 0);
                }
            }
        } catch (Throwable ignored) {
        }

        handler.postDelayed(this::finish, MAX_RING_MS);
    }

    private void stopAlarm() {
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
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopAlarm();
        try {
            stopService(new Intent(this, AlarmSoundService.class));
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
