package com.medreminder.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 到点提醒接收器：发通知，并安排"重复提醒"（直到服用为止）。
 */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        long medId = intent.getLongExtra(AlarmScheduler.EXTRA_MED_ID, -1);
        String name = intent.getStringExtra(AlarmScheduler.EXTRA_MED_NAME);
        String dosage = intent.getStringExtra(AlarmScheduler.EXTRA_MED_DOSAGE);
        if (medId < 0) return;

        // 【关键校验】先确认这条用药计划是否还存在。
        // 药品被删除后，已排定的闹钟仍会到点触发；若在此不拦截，
        // isTaken() 对已删除的 id 恒为 false，就会反复发通知并无限排下一次重复提醒。
        Medication current = null;
        for (Medication m : new MedStore(context).loadAll()) {
            if (m.id == medId) {
                current = m;
                break;
            }
        }
        if (current == null) {
            android.util.Log.i("MedAlarm", "skip: medication removed id=" + medId);
            // 撤销残余通知，并清掉该 id 的所有闹钟（正常提醒 + 稍后提醒）
            new Notifier(context).cancel(medId);
            new AlarmScheduler(context).cancel(medId);
            return;
        }
        // 名称、剂量取存储里的最新值，编辑后提示内容也能同步
        name = current.name;
        dosage = current.dosage;

        // 检查是否已服用（如果已被其他方式标记，则不再提醒）
        // 注意：历史记录以"计划时间"为键，必须用计划时间去查，
        // 用当前时分查会导致重复提醒阶段永远查不到、闹钟停不下来。
        java.util.Calendar now = java.util.Calendar.getInstance();
        HistoryStore hs = new HistoryStore(context);
        int y = now.get(java.util.Calendar.YEAR);
        int mo = now.get(java.util.Calendar.MONTH) + 1;
        int d = now.get(java.util.Calendar.DAY_OF_MONTH);

        int planHour = intent.getIntExtra(AlarmScheduler.EXTRA_PLAN_HOUR, -1);
        int planMinute = intent.getIntExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, -1);
        if (planHour < 0 || planMinute < 0) {
            // 兼容旧闹钟：回落到计划表中的设定时间
            planHour = current.hour;
            planMinute = current.minute;
        }
        if (planHour < 0) return;

        if (hs.isTaken(medId, y, mo, d, planHour, planMinute)) {
            android.util.Log.i("MedAlarm", "skip: already taken med=" + medId
                    + " date=" + y + "-" + mo + "-" + d
                    + " plan=" + planHour + ":" + planMinute);
            // 已服用：撤销残余通知，并把**下一次（明天）**的提醒排上
            new Notifier(context).cancel(medId);
            new AlarmScheduler(context).rescheduleAfterTaken(medId);
            return;
        }

        android.util.Log.i("MedAlarm", "notify med=" + medId + " name=" + name
                + " plan=" + planHour + ":" + planMinute);

        // 是否升格为「全屏闹钟」：
        //   ① 这条药自己勾了「全屏响铃」→ 立刻升格
        //   ② 全局超时阈值：计划时间已过去 N 分钟仍未服用 → 升格
        // 规则保持不变：到点那一刻只是普通通知，不抢屏。
        boolean escalate = current.loud;
        if (!escalate) {
            int esc = new SettingsStore(context).getEscalateMinutes();
            if (esc > 0) {
                java.util.Calendar plan = java.util.Calendar.getInstance();
                plan.set(java.util.Calendar.HOUR_OF_DAY, planHour);
                plan.set(java.util.Calendar.MINUTE, planMinute);
                plan.set(java.util.Calendar.SECOND, 0);
                plan.set(java.util.Calendar.MILLISECOND, 0);
                long elapsed = System.currentTimeMillis() - plan.getTimeInMillis();
                if (elapsed >= esc * 60_000L) escalate = true;
            }
        }
        android.util.Log.i("MedAlarm", "escalate=" + escalate + " med=" + medId);

        // 发通知（超级岛走的就是这条，平时只发它，不吵人）。
        // 是否携带「全屏意图」由 escalate 决定 —— 普通提醒绝不附带，否则系统会自己把界面弹出来。
        new Notifier(context).notify(medId, name, dosage, planHour, planMinute, escalate);

        if (escalate) {
            // 升格之后才由 App 自己放声音（保持原有规则，不在到点那一刻直接响）。
            // setAlarmClock 的精确闹钟广播给前台服务启动豁免，所以这里起得来。
            try {
                Intent svc = new Intent(context, AlarmSoundService.class);
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(svc);
                } else {
                    context.startService(svc);
                }
            } catch (Throwable t) {
                android.util.Log.w("MedSound", "start service failed: " + t);
            }

            // 应用在后台时不许起界面，Android 10 起强制；拿到「显示在其他应用上层」
            // 权限后系统才放行。没有权限时这里会被拦，但响铃服务仍在跑，不影响兜底。
            try {
                Intent act = new Intent(context, AlarmActivity.class);
                act.putExtra(AlarmActivity.EXTRA_MED_ID, medId);
                act.putExtra(AlarmActivity.EXTRA_MED_NAME, name);
                act.putExtra(AlarmActivity.EXTRA_MED_DOSAGE, dosage);
                act.putExtra(AlarmActivity.EXTRA_PLAN_HOUR, planHour);
                act.putExtra(AlarmActivity.EXTRA_PLAN_MINUTE, planMinute);
                act.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                context.startActivity(act);
            } catch (Throwable t) {
                android.util.Log.w("MedAlarm", "start activity blocked: " + t);
            }
        }

        // 安排下一次重复提醒（间隔可配置）
        scheduleRepeat(context, medId, name, dosage, planHour, planMinute);
    }

    private void scheduleRepeat(Context context, long medId, String name, String dosage,
                                int planHour, int planMinute) {
        int interval = new SettingsStore(context).getRepeatMinutes();
        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.putExtra(AlarmScheduler.EXTRA_MED_ID, medId);
        intent.putExtra(AlarmScheduler.EXTRA_MED_NAME, name);
        intent.putExtra(AlarmScheduler.EXTRA_MED_DOSAGE, dosage);
        intent.putExtra(AlarmScheduler.EXTRA_PLAN_HOUR, planHour);
        intent.putExtra(AlarmScheduler.EXTRA_PLAN_MINUTE, planMinute);
        // 重复提醒必须用独立的 requestCode。
        // 原来和正常提醒共用 medId*1000，同一个 PendingIntent 会互相覆盖 ——
        // 排了「10 分钟后再响」就把明天的正常提醒冲掉了；
        // 也导致「关闭响铃」没法只取消这一轮。
        int requestCode = (int) (medId % 100000) + AlarmScheduler.REPEAT_OFFSET;
        PendingIntent pi = PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long triggerAt = System.currentTimeMillis() + interval * 60_000L;
        // 重复提醒同样走「闹钟级」，保证在省电状态下也不会被延迟
        new AlarmScheduler(context).scheduleAlarmClock(triggerAt, pi, requestCode);
    }
}
