package com.medreminder.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 特殊日期前夜提醒。
 * 在「特殊标记星期」的前一天晚上到点触发：提醒明天要服的药，并排下一次。
 * 用的是和服药提醒同一个通知渠道，所以优先级、响铃、震动完全一致。
 */
public class SpecialReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        new Notifier(context).notifySpecialReminder();
        // 发完立刻排下一次，否则只会响这么一次
        new AlarmScheduler(context).scheduleSpecialReminder();
    }
}
