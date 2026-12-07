package com.medreminder.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 「测试提醒」入口。
 *
 * 业界做法（MedTimer、Alarvo 等）都会内置一个走真实链路的测试提醒：
 * 用户锁屏放桌上，几十秒后真的响一次，权限、声音、全屏是否正常一目了然，
 * 而不是等到该吃药的时候才发现坏了。
 *
 * 这个入口**不读也不写任何用药数据**，只发一条通知，
 * 因此可以安全地反复触发，不会污染服药记录。
 */
public class TestReminderReceiver extends BroadcastReceiver {
    public static final String ACTION_TEST = "com.medreminder.app.ACTION_TEST_REMINDER";

    @Override
    public void onReceive(Context context, Intent intent) {
        int h = intent.getIntExtra("hour", -1);
        int m = intent.getIntExtra("minute", -1);
        if (h < 0 || m < 0) {
            java.util.Calendar c = java.util.Calendar.getInstance();
            h = c.get(java.util.Calendar.HOUR_OF_DAY);
            m = c.get(java.util.Calendar.MINUTE);
        }
        String name = intent.getStringExtra("name");
        if (name == null) name = "测试提醒";
        // 只发通知，不带全屏意图、不额外播声音 —— 这样测出来的才是「普通通知」本身的真实表现。
        new Notifier(context).notify(999, name, "1 片", h, m);
    }
}
