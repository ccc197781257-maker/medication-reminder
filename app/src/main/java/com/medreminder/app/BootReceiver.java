package com.medreminder.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 闹钟重注册接收器。
 * 覆盖三类场景：
 *   1. 开机（BOOT_COMPLETED）—— 系统清空所有闹钟后恢复
 *   2. 应用被覆盖安装/更新（MY_PACKAGE_REPLACED）—— 系统同样会清空闹钟，
 *      这是「更新后当天收不到提醒」的根因，必须显式恢复
 *   3. 自定义 ACTION_RESCHEDULE —— 供兜底模块定时唤醒时触发
 */
public class BootReceiver extends BroadcastReceiver {
    public static final String ACTION_RESCHEDULE = "com.medreminder.app.ACTION_RESCHEDULE";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        if (action.equals(Intent.ACTION_BOOT_COMPLETED) ||
                action.equals("android.intent.action.QUICKBOOT_POWERON") ||
                action.equals(Intent.ACTION_MY_PACKAGE_REPLACED) ||
                action.equals(ACTION_RESCHEDULE)) {
            new AlarmScheduler(context).scheduleAll();
            WidgetUpdater.updateAll(context);
            // 顺手整理通知渠道：构造 Notifier 会清掉旧版遗留的重复渠道。
            // 放在这里，覆盖安装完成后立刻生效，不必等用户打开 App。
            try {
                new Notifier(context);
            } catch (Throwable ignored) {
            }
        }
    }
}
