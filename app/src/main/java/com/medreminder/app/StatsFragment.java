package com.medreminder.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import java.util.Calendar;
import java.util.List;
import java.util.Map;

/** 统计页：今日完成率 + 连续打卡 + 近 7 天趋势 + 累计 */
public class StatsFragment extends Fragment {

    private MedStore store;
    private HistoryStore history;
    private int lastRendered = -1;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_stats, parent, false);
    }

    @Override
    public void onResume() {
        super.onResume();
        // 数据没变就不重建
        if (lastRendered != DataVersion.get()) render();
    }

    private void render() {
        lastRendered = DataVersion.get();
        View root = getView();
        if (root == null) return;
        store = new MedStore(requireContext());
        history = new HistoryStore(requireContext());

        TextView subtitle = root.findViewById(R.id.stats_subtitle);
        Calendar c = Calendar.getInstance();
        String[] weeks = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        subtitle.setText((c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH)
                + "日 " + weeks[c.get(Calendar.DAY_OF_WEEK) - 1]);

        // ── 今日完成率 ──
        int[] today = dayStats(0);
        int total = today[0], taken = today[1];
        RingProgressView ring = root.findViewById(R.id.stats_today_ring);
        boolean allDone = total > 0 && taken >= total;
        // 壁纸模式：未走完的一圈用半透明白，深色主题的 #38383A 在壁纸上是一圈黑
        boolean wp = new SettingsStore(requireContext()).isWallpaperMode();
        ring.setTrackColor(wp ? 0x33FFFFFF
                : ContextCompat.getColor(requireContext(), R.color.progress_track));
        ring.setProgressColor(ContextCompat.getColor(requireContext(),
                allDone ? R.color.success : R.color.primary));
        ring.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        ring.setProgress(total > 0 ? taken / (float) total : 0f);
        ring.setLabel(taken + "/" + total);
        TextView todayLine = root.findViewById(R.id.stats_today_line);
        if (total == 0) todayLine.setText("今天没有用药安排");
        else if (allDone) todayLine.setText("全部完成，做得很好");
        else todayLine.setText("已完成 " + taken + " 项，还剩 " + (total - taken) + " 项");

        // ── 连续打卡 ──
        int streak = computeStreak();
        ((TextView) root.findViewById(R.id.stats_streak_num)).setText(String.valueOf(streak));
        TextView streakHint = root.findViewById(R.id.stats_streak_hint);
        if (streak == 0) streakHint.setText("今天开始，一天不落");
        else streakHint.setText("连续 " + streak + " 天全部按时");

        // ── 累计 ──
        ((TextView) root.findViewById(R.id.stats_total))
                .setText("累计服药 " + totalTakenEvents() + " 次");

        // ── 明天是特殊标记日时的预告 ──
        TextView tomorrow = root.findViewById(R.id.stats_tomorrow);
        if (tomorrow != null) {
            String tip = buildTomorrowTip();
            if (tip.isEmpty()) {
                tomorrow.setVisibility(View.GONE);
            } else {
                tomorrow.setText(tip);
                tomorrow.setVisibility(View.VISIBLE);
            }
        }

        // ── 近 7 天趋势 ──
        buildTrend(root.findViewById(R.id.stats_trend));
    }

    /**
     * 明天是「特殊标记星期」时，给出明天的用药预告。
     *
     * 只显示**比平常多出来的那种药**（只在特殊日吃、平时不吃的那一种），
     * 不列全部用药 —— 列表里已经在今日页看得到，这里只做个提示。
     * 平常基准取最近一个「非特殊标记日」的用药集合。
     */
    private String buildTomorrowTip() {
        Calendar t = Calendar.getInstance();
        t.add(Calendar.DAY_OF_MONTH, 1);
        int dow0 = t.get(Calendar.DAY_OF_WEEK) - 1;      // 0=周日

        java.util.Set<String> special = new SettingsStore(requireContext()).getSpecialDows();
        if (!special.contains(String.valueOf(plainDow(dow0)))) return "";

        List<Medication> tomorrowMeds = store.medsForDay(dow0);
        if (tomorrowMeds.isEmpty()) return "";

        // 往前找最近一个非特殊标记日，用它的药作为「平常」基准
        java.util.Set<Long> normalIds = new java.util.HashSet<>();
        for (int i = 1; i <= 7; i++) {
            Calendar d = (Calendar) t.clone();
            d.add(Calendar.DAY_OF_MONTH, -i);
            int d0 = d.get(Calendar.DAY_OF_WEEK) - 1;
            if (special.contains(String.valueOf(plainDow(d0)))) continue;
            for (Medication m : store.medsForDay(d0)) normalIds.add(m.id);
            break;
        }

        // 明天比平常多出来的药
        List<Medication> extra = new java.util.ArrayList<>();
        for (Medication m : tomorrowMeds) {
            if (!normalIds.contains(m.id)) extra.add(m);
        }
        if (extra.isEmpty()) return "";
        java.util.Collections.sort(extra, (a, b) ->
                (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute));

        // 只说那一种
        return "明天该喝 " + extra.get(0).name + " 了";
    }

    /** Calendar 的 0=周日 转成设置里用的 1=周一 … 7=周日 */
    private int plainDow(int dow0) {
        return (dow0 == 0) ? 7 : dow0;
    }

    /** 第 offset 天前的用药统计：[总数, 已服用数]。offset=0 即今天 */
    private int[] dayStats(int offset) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, -offset);
        int dow = c.get(Calendar.DAY_OF_WEEK) - 1;
        List<Medication> meds = store.medsForDay(dow);
        int taken = 0;
        for (Medication m : meds) {
            if (history.isTaken(m.id, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                    c.get(Calendar.DAY_OF_MONTH), m.hour, m.minute)) taken++;
        }
        return new int[]{meds.size(), taken};
    }

    /**
     * 连续打卡天数：从今天往前数「全部按时」的天数。
     * 今天还没完成不算断（跳过今天继续数昨天）；没安排的日子跳过。
     */
    private int computeStreak() {
        int streak = 0;
        for (int off = 0; off < 366; off++) {
            int[] s = dayStats(off);
            if (s[0] == 0) continue;               // 没安排，跳过
            boolean allDone = s[1] >= s[0];
            if (allDone) {
                streak++;
            } else if (off == 0) {
                continue;                          // 今天还没完成，不算断
            } else {
                break;
            }
        }
        return streak;
    }

    /** 累计已服药次数：历史记录里所有「药id集合」的大小之和 */
    private int totalTakenEvents() {
        int total = 0;
        try {
            SharedPreferences sp = requireContext()
                    .getSharedPreferences("history", Context.MODE_PRIVATE);
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                Object v = e.getValue();
                if (v instanceof java.util.Set) total += ((java.util.Set<?>) v).size();
            }
        } catch (Throwable ignored) {
        }
        return total;
    }

    /**
     * 近 7 天柱状趋势。
     *
     * 柱高 = 当天**要服的药数**，不是完成率。
     * 用完成率的话，只要每天都吃完，柱子全是满高，5 颗和 6 颗看起来完全一样。
     * 颜色仍表示完成情况：绿=全部完成，蓝=有漏服，灰=当天没有安排。
     */
    private void buildTrend(LinearLayout row) {
        if (row == null) return;
        row.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        String[] wnames = {"日", "一", "二", "三", "四", "五", "六"};
        int maxH = (int) (84 * d);
        boolean wp = new SettingsStore(requireContext()).isWallpaperMode();
        int trackColor = wp ? 0x33FFFFFF
                : ContextCompat.getColor(requireContext(), R.color.progress_track);

        // 先把 7 天的药数算出来，用最大值做归一化基准
        int[] totals = new int[7];
        int[] takenArr = new int[7];
        int maxCount = 1;
        for (int i = 0; i < 7; i++) {
            int[] s = dayStats(6 - i);
            totals[i] = s[0];
            takenArr[i] = s[1];
            if (s[0] > maxCount) maxCount = s[0];
        }

        for (int i = 0; i < 7; i++) {
            int off = 6 - i;
            Calendar c = Calendar.getInstance();
            c.add(Calendar.DAY_OF_MONTH, -off);
            int total = totals[i], taken = takenArr[i];

            LinearLayout col = new LinearLayout(requireContext());
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            col.setLayoutParams(clp);

            // 柱顶标注当天药数，5 和 6 的差别一眼能读出来
            TextView num = new TextView(requireContext());
            num.setText(total == 0 ? "" : String.valueOf(total));
            num.setTextSize(11);
            num.setTypeface(Typeface.DEFAULT_BOLD);
            num.setTextColor(ContextCompat.getColor(requireContext(),
                    total == 0 ? R.color.text_hint : R.color.text_secondary));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.bottomMargin = (int) (4 * d);
            num.setLayoutParams(nlp);
            col.addView(num);

            View bar = new View(requireContext());
            int barH;
            int color;
            if (total == 0) {
                barH = (int) (4 * d);
                color = trackColor;
            } else {
                barH = Math.max((int) (10 * d), (int) (maxH * (total / (float) maxCount)));
                color = (taken >= total)
                        ? ContextCompat.getColor(requireContext(), R.color.success)
                        : ContextCompat.getColor(requireContext(), R.color.primary);
            }
            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            gd.setCornerRadius(5 * d);
            gd.setColor(color);
            bar.setBackground(gd);
            bar.setLayoutParams(new LinearLayout.LayoutParams((int) (18 * d), barH));
            col.addView(bar);

            TextView wd = new TextView(requireContext());
            wd.setText(wnames[c.get(Calendar.DAY_OF_WEEK) - 1]);
            wd.setTextSize(11);
            wd.setTypeface(Typeface.DEFAULT_BOLD);
            wd.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wlp.topMargin = (int) (6 * d);
            wd.setLayoutParams(wlp);
            col.addView(wd);

            row.addView(col);
        }
    }
}
