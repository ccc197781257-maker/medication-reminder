package com.medreminder.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 小部件更新器 */
public class WidgetUpdater {

    public static void updateAll(Context context) {
        // 全程兜底：任何异常都不允许抛给系统，否则桌面显示「载入小部件时出现问题」
        try {
            AppWidgetManager awm = AppWidgetManager.getInstance(context);

            int[] smallIds = awm.getAppWidgetIds(
                    new ComponentName(context, com.medreminder.app.widget.MedWidgetSmall.class));
            if (smallIds != null && smallIds.length > 0) {
                RemoteViews v = buildSmall(context);
                if (v != null) awm.updateAppWidget(smallIds, v);
            }

            int[] largeIds = awm.getAppWidgetIds(
                    new ComponentName(context, com.medreminder.app.widget.MedWidgetLarge.class));
            if (largeIds != null && largeIds.length > 0) {
                RemoteViews v = buildLarge(context, R.layout.widget_large);
                if (v != null) awm.updateAppWidget(largeIds, v);
            }

            // 几乎全透版大部件（布局结构相同，只是背景 drawable 不同）
            int[] clearIds = awm.getAppWidgetIds(
                    new ComponentName(context, com.medreminder.app.widget.MedWidgetLargeClear.class));
            if (clearIds != null && clearIds.length > 0) {
                RemoteViews v = buildLarge(context, R.layout.widget_large_clear);
                if (v != null) awm.updateAppWidget(clearIds, v);
            }
        } catch (Throwable ignored) {
            // 静默吞掉，避免 widget 渲染崩溃
        }
    }

    private static List<Medication> todayMeds(Context context) {
        Calendar c = Calendar.getInstance();
        int dow = c.get(Calendar.DAY_OF_WEEK) - 1;
        List<Medication> list = new MedStore(context).medsForDay(dow);
        Collections.sort(list, new Comparator<Medication>() {
            @Override
            public int compare(Medication a, Medication b) {
                return (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute);
            }
        });
        return list;
    }

    private static Calendar now() {
        return Calendar.getInstance();
    }

    private static boolean isTaken(Context ctx, Medication m) {
        Calendar c = now();
        return new HistoryStore(ctx).isTaken(m.id,
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
                m.hour, m.minute);
    }

    /** 下一条待服用的药（未服用且时间最近） */
    private static Medication nextMed(Context context) {
        Calendar c = now();
        int nowMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        List<Medication> list = todayMeds(context);
        for (Medication m : list) {
            if (!isTaken(context, m) && (m.hour * 60 + m.minute) >= nowMin) return m;
        }
        for (Medication m : list) {
            if (!isTaken(context, m)) return m;
        }
        return null;
    }

    /** 2×2：下一条药 / 完成态 */
    private static RemoteViews buildSmall(Context context) {
        try {
            RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_small);
            Medication next = nextMed(context);
            List<Medication> all = todayMeds(context);
            if (next != null) {
                v.setTextViewText(R.id.w_label, "下次服药");
                v.setTextViewText(R.id.w_time, next.timeString());
                v.setTextViewText(R.id.w_name, next.name);
                v.setTextViewText(R.id.w_dosage,
                        next.dosage != null && !next.dosage.isEmpty() ? next.dosage : "");
                v.setTextColor(R.id.w_time, context.getColor(R.color.text_primary));
            } else if (!all.isEmpty()) {
                // 全部完成
                v.setTextViewText(R.id.w_label, "今日状态");
                v.setTextViewText(R.id.w_time, "✓");
                v.setTextViewText(R.id.w_name, "今日已全部完成");
                v.setTextViewText(R.id.w_dosage, "做得很好，继续保持");
                v.setTextColor(R.id.w_time, context.getColor(R.color.success));
            } else {
                // 今天没安排
                v.setTextViewText(R.id.w_label, "今日状态");
                v.setTextViewText(R.id.w_time, "—");
                v.setTextViewText(R.id.w_name, "今天没有用药安排");
                v.setTextViewText(R.id.w_dosage, "");
                v.setTextColor(R.id.w_time, context.getColor(R.color.text_primary));
            }

            Intent open = new Intent(context, MainActivity.class);
            PendingIntent openPi = PendingIntent.getActivity(
                    context, 11, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            v.setOnClickPendingIntent(R.id.w_root, openPi);
            return v;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 4×2：今日清单（严格按时间升序，最近服用的置顶，绝不回补）。
     *  layoutId 决定背景透明度：widget_large（半透）/ widget_large_clear（几乎全透），
     *  两者 id 完全一致，仅根背景不同。 */
    private static RemoteViews buildLarge(Context context, int layoutId) {
        try {
            RemoteViews v = new RemoteViews(context.getPackageName(), layoutId);
            Calendar c = now();
            v.setTextViewText(R.id.wl_date,
                    (c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH) + "日");

            List<Medication> list = todayMeds(context);
            // 分离已服用 / 未服用（list 已按时间升序）。
            List<Medication> takenList = new ArrayList<>();
            List<Medication> pendingList = new ArrayList<>();
            for (Medication m : list) {
                if (isTaken(context, m)) takenList.add(m); else pendingList.add(m);
            }
            int total = list.size();
            int takenCount = takenList.size();

            // 展示窗口：最近喝过的那个置顶，下面接「接下来要喝的」（按时间升序）。
            // 关键：绝不回补更早已服用的 —— 否则早的药会跑到晚的药后面，顺序乱掉。
            List<Medication> window = new ArrayList<>();
            if (!pendingList.isEmpty()) {
                if (!takenList.isEmpty()) window.add(takenList.get(takenList.size() - 1));
                for (Medication m : pendingList) {
                    if (window.size() >= 4) break;
                    window.add(m);
                }
            }

            int[] rowIds = {R.id.wl_row1, R.id.wl_row2, R.id.wl_row3, R.id.wl_row4};
            int[] timeIds = {R.id.wl_time1, R.id.wl_time2, R.id.wl_time3, R.id.wl_time4};
            int[] nameIds = {R.id.wl_name1, R.id.wl_name2, R.id.wl_name3, R.id.wl_name4};

            if (list.isEmpty()) {
                // 空态：今天没安排
                for (int id : rowIds) v.setViewVisibility(id, View.GONE);
                v.setViewVisibility(R.id.wl_progress_row, View.GONE);
                v.setViewVisibility(R.id.wl_done, View.GONE);
                v.setViewVisibility(R.id.wl_empty, View.VISIBLE);
            } else if (pendingList.isEmpty()) {
                // 全部完成态：绿色大勾 + 鼓励语
                for (int id : rowIds) v.setViewVisibility(id, View.GONE);
                v.setViewVisibility(R.id.wl_progress_row, View.GONE);
                v.setViewVisibility(R.id.wl_empty, View.GONE);
                v.setViewVisibility(R.id.wl_done, View.VISIBLE);
            } else {
                // 正常列表 + 底部进度
                v.setViewVisibility(R.id.wl_empty, View.GONE);
                v.setViewVisibility(R.id.wl_done, View.GONE);
                v.setViewVisibility(R.id.wl_progress_row, View.VISIBLE);
                v.setTextViewText(R.id.wl_progress, "已完成 " + takenCount + " / " + total);
                int count = Math.min(window.size(), 4);
                for (int i = 0; i < 4; i++) {
                    if (i < count) {
                        Medication m = window.get(i);
                        boolean taken = isTaken(context, m);
                        v.setViewVisibility(rowIds[i], View.VISIBLE);
                        v.setTextViewText(timeIds[i], m.timeString());
                        String nm = m.name + (m.dosage != null && !m.dosage.isEmpty() ? " · " + m.dosage : "");
                        if (taken) {
                            // 已服用：打勾 + 整行变淡，一眼区分「已喝 / 未喝」
                            v.setTextViewText(nameIds[i], "✓ " + nm);
                            v.setTextColor(nameIds[i], context.getColor(R.color.text_hint));
                            v.setTextColor(timeIds[i], context.getColor(R.color.text_hint));
                        } else {
                            v.setTextViewText(nameIds[i], nm);
                            v.setTextColor(nameIds[i], context.getColor(R.color.text_primary));
                            v.setTextColor(timeIds[i], context.getColor(R.color.text_secondary));
                        }
                    } else {
                        v.setViewVisibility(rowIds[i], View.GONE);
                    }
                }
            }

            Intent open = new Intent(context, MainActivity.class);
            PendingIntent openPi = PendingIntent.getActivity(
                    context, 12, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            v.setOnClickPendingIntent(R.id.wl_root, openPi);
            return v;
        } catch (Throwable t) {
            return null;
        }
    }
}
