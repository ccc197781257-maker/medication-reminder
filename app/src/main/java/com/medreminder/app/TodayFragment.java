package com.medreminder.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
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

/** 今日用药 Fragment */
public class TodayFragment extends Fragment {

    /** 外部（通知按钮 / 桌面小部件 / 超级岛）改动服用状态后广播此动作，本页收到即重建 */
    public static final String ACTION_DATA_CHANGED = "com.medreminder.app.ACTION_DATA_CHANGED";

    private LinearLayout medListContainer;
    private MedStore store;
    private HistoryStore history;

    private final BroadcastReceiver dataChangedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };
    private boolean receiverRegistered = false;
    private int lastRendered = -1;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_today, parent, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        store = new MedStore(requireContext());
        history = new HistoryStore(requireContext());
        medListContainer = view.findViewById(R.id.med_list);
    }

    @Override
    public void onResume() {
        super.onResume();
        registerDataReceiver();
        // 数据没变就不重绘：切回本页时省掉整屏 View 重建
        if (lastRendered != DataVersion.get()) refresh();
    }

    @Override
    public void onPause() {
        super.onPause();
        unregisterDataReceiver();
    }

    private void registerDataReceiver() {
        if (receiverRegistered) return;
        IntentFilter f = new IntentFilter(ACTION_DATA_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            requireContext().registerReceiver(dataChangedReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            requireContext().registerReceiver(dataChangedReceiver, f);
        }
        receiverRegistered = true;
    }

    private void unregisterDataReceiver() {
        if (!receiverRegistered) return;
        try {
            requireContext().unregisterReceiver(dataChangedReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        receiverRegistered = false;
    }

    /** 首页副标题：就写日期，不写问候语（用户要求） */
    private void updateDateTitle() {
        View root = getView();
        if (root == null) return;
        TextView tv = root.findViewById(R.id.today_date);
        if (tv == null) return;
        Calendar c = Calendar.getInstance();
        String[] weeks = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        tv.setText((c.get(Calendar.MONTH) + 1) + "月"
                + c.get(Calendar.DAY_OF_MONTH) + "日 " + weeks[c.get(Calendar.DAY_OF_WEEK) - 1]);
    }

    /** 按小时返回时间段名，用于分组（iOS 提醒事项风格）。
     *  9 点及以前算「早晨」，10:00 起才算「上午」。 */
    private String sectionOf(int hour) {
        if (hour < 6) return "凌晨";
        if (hour <= 9) return "早晨";
        if (hour < 12) return "上午";
        if (hour < 14) return "中午";
        if (hour < 18) return "下午";
        if (hour < 22) return "晚上";
        return "夜间";
    }

    /** 按小时返回「上午/下午/晚上」三大块（深浅色模式用）。9 点及以前算「早上」 */
    private String bigSectionOf(int hour) {
        if (hour <= 9) return "早上";
        if (hour < 12) return "上午";
        if (hour < 18) return "下午";
        return "晚上";
    }

    /** 时间段分组标题：小号次级色，左侧内缩，与 iOS 分组标题一致 */
    private TextView sectionHeader(String text) {
        TextView t = new TextView(requireContext());
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        float d = getResources().getDisplayMetrics().density;
        t.setPadding((int) (4 * d), (int) (18 * d), (int) (4 * d), (int) (8 * d));
        return t;
    }

    /** 1px 分隔线（iOS 分组列表的细线，替代原先的卡片边框） */
    private View hairline() {
        View v = new View(requireContext());
        v.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.divider));
        float d = getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, (int) d));
        // iOS 的分组列表分隔线不顶到卡片边，左侧从内容起点开始
        // （时间列 58dp + 与药名的间距 14dp）
        lp.leftMargin = (int) (72 * d);
        v.setLayoutParams(lp);
        return v;
    }

    private void refresh() {
        lastRendered = DataVersion.get();
        if (medListContainer == null) return;
        medListContainer.removeAllViews();
        updateDateTitle();

        Calendar c = Calendar.getInstance();
        int dow = c.get(Calendar.DAY_OF_WEEK) - 1;
        List<Medication> list = store.medsForDay(dow);
        java.util.Collections.sort(list, (a, b) ->
                (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute));

        if (list.isEmpty()) {
            // 空态：隐藏摘要卡与列表卡，只留一句提示
            View root = getView();
            if (root != null) {
                View summary = root.findViewById(R.id.today_summary);
                if (summary != null) summary.setVisibility(View.GONE);
                View card = root.findViewById(R.id.med_card);
                if (card != null) card.setVisibility(View.GONE);
                TextView empty = root.findViewById(R.id.today_empty);
                if (empty != null) {
                    empty.setText(R.string.no_med_today);
                    empty.setVisibility(View.VISIBLE);
                }
            }
            return;
        }

        // 有内容：恢复卡片显示
        View rootView = getView();
        if (rootView != null) {
            View card = rootView.findViewById(R.id.med_card);
            if (card != null) card.setVisibility(View.VISIBLE);
            TextView emptyTv = rootView.findViewById(R.id.today_empty);
            if (emptyTv != null) emptyTv.setVisibility(View.GONE);
        }

        // 填充摘要卡：今日共 N 项，已完成 M 项
        int total = list.size();
        int takenCount = 0;
        Calendar cc = Calendar.getInstance();
        for (Medication mm : list) {
            if (history.isTaken(mm.id, cc.get(Calendar.YEAR), cc.get(Calendar.MONTH) + 1,
                    cc.get(Calendar.DAY_OF_MONTH), mm.hour, mm.minute)) takenCount++;
        }
        updateSummary(total, takenCount);

        // 分组：
        //   壁纸模式 = 细分组（凌晨/早晨/上午/中午/下午/晚上/夜间），独立卡片；
        //   浅色/深色模式 = 「上午/下午/晚上」三大块，块之间用横线分开。
        boolean wallpaper = new SettingsStore(requireContext()).isWallpaperMode();
        String lastSection = null;
        LinearLayout currentBlock = null;   // 深浅色模式下当前「大块」容器
        for (Medication m : list) {
            String section = wallpaper ? sectionOf(m.hour) : bigSectionOf(m.hour);
            if (!section.equals(lastSection)) {
                if (lastSection != null && !wallpaper) {
                    // 三大块之间：横线分隔
                    medListContainer.addView(hairline());
                }
                medListContainer.addView(sectionHeader(section));
                lastSection = section;
                if (!wallpaper) {
                    // 深浅色模式：为该时段创建一块大卡片，装该时段所有药
                    currentBlock = new LinearLayout(requireContext());
                    currentBlock.setOrientation(LinearLayout.VERTICAL);
                    currentBlock.setBackgroundResource(R.drawable.bg_card);
                    float dd = getResources().getDisplayMetrics().density;
                    currentBlock.setPadding((int) (16 * dd), 0, (int) (16 * dd), 0);
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    blp.bottomMargin = (int) (12 * dd);
                    medListContainer.addView(currentBlock, blp);
                }
            }
            View card = getLayoutInflater().inflate(R.layout.item_medication, medListContainer, false);

            // 深浅色大块模式：药卡去掉自身背景和底部 margin，由「大块」提供背景；
            // 壁纸模式：保持每药独立卡片。
            if (!wallpaper) {
                card.setBackground(null);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                clp.bottomMargin = 0;
                card.setLayoutParams(clp);
            }

            TextView name = card.findViewById(R.id.med_name);
            TextView time = card.findViewById(R.id.med_time);
            TextView dosage = card.findViewById(R.id.med_dosage);
            TextView repeat = card.findViewById(R.id.med_repeat);
            View takenBtn = card.findViewById(R.id.btn_taken);
            android.widget.ImageView icon = card.findViewById(R.id.med_icon);

            name.setText(m.name);
            time.setText(m.timeString());
            dosage.setText(m.dosage != null && !m.dosage.isEmpty() ? m.dosage : "");
            repeat.setText(m.weekdayString());
            // 图标：根据设置开关决定首页是否显示（通知图标不受此开关影响）
            if (icon != null) {
                boolean showIcon = new SettingsStore(requireContext()).isShowMedIcon();
                icon.setVisibility(showIcon ? View.VISIBLE : View.GONE);
                icon.setImageResource(m.pillIcon());
            }

            boolean taken = history.isTaken(m.id,
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                    c.get(Calendar.DAY_OF_MONTH), m.hour, m.minute);

            updateTakenUi(card, taken, takenBtn);
            card.setTag(m.id);

            takenBtn.setOnClickListener(v -> {
                boolean nowTaken = !history.isTaken(m.id,
                        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                        c.get(Calendar.DAY_OF_MONTH), m.hour, m.minute);
                if (nowTaken) {
                    history.markTaken(m.id,
                            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                            c.get(Calendar.DAY_OF_MONTH), m.hour, m.minute);
                    new Notifier(requireContext()).cancel(m.id);
                    // 停掉重复提醒，同时把该药**下一次（明天）**的提醒排上
                    new AlarmScheduler(requireContext()).rescheduleAfterTaken(m.id);
                    // 对号弹跳动画：缩小 → 回弹到 1，再给一点过冲
                    takenBtn.animate().cancel();
                    takenBtn.setScaleX(0.4f);
                    takenBtn.setScaleY(0.4f);
                    takenBtn.animate()
                            .scaleX(1f).scaleY(1f)
                            .setDuration(280)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(2.5f))
                            .start();
                    // 震动：加强版——先短促一下，再一个稍长的确认震动
                    takenBtn.performHapticFeedback(
                            android.view.HapticFeedbackConstants.LONG_PRESS);
                    takenBtn.performHapticFeedback(
                            android.view.HapticFeedbackConstants.CONFIRM);
                } else {
                    history.unmarkTaken(m.id,
                            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                            c.get(Calendar.DAY_OF_MONTH), m.hour, m.minute);
                }
                // 单卡样式 + 顶部摘要卡（今日用药 M / N）同步重算
                recalcAll();
                WidgetUpdater.updateAll(requireContext());
            });

            card.setOnClickListener(v -> {
                Intent i = new Intent(requireContext(), EditActivity.class);
                i.putExtra("mode", "edit");
                i.putExtra("med_id", m.id);
                startActivity(i);
            });

            if (!wallpaper && currentBlock != null) {
                // 深浅色大块模式：药放进当前大块，块内药之间用细线分隔
                if (currentBlock.getChildCount() > 0) currentBlock.addView(hairline());
                currentBlock.addView(card);
            } else {
                medListContainer.addView(card);
            }
        }
    }

    /** 全部完成时的鼓励语（按日期轮换，30 条） */
    private static final String[] ENCOURAGEMENTS = {
            "今天一次都没落下，这份坚持很了不起。",
            "按时服药这件事，你今天做得非常好。",
            "全部完成。慢慢来，但别停下。",
            "了不起，自律的人值得被认真对待。",
            "今天也好好照顾了自己，继续保持。",
            "一日不落，健康就是这么攒出来的。",
            "完成得很漂亮，明天见。",
            "你把该做的事做到了，安心休息吧。",
            "每一次按时，都是给未来的自己存健康。",
            "不声不响地把事做完，真棒。",
            "身体是长跑，你今天的每一步都算数。",
            "今天也没辜负自己，好样的。",
            "坚持这件事，你比想象中做得好。",
            "认真吃药的人，运气不会太差。",
            "一天不落，就是最稳的进步。",
            "你对自己负责的样子，真的很好。",
            "健康没有捷径，但你有恒心。",
            "又一天圆满收工，早点休息。",
            "小小的坚持，会变成大大的健康。",
            "不偷懒的你，值得一句夸奖。",
            "照顾好自己，就是最大的本事。",
            "今天也稳稳当当地做到了。",
            "你比昨天又靠谱了一点。",
            "每一粒药，都是对自己的温柔。",
            "完成打卡，今天你很完整。",
            "自律让你闪闪发光。",
            "说到做到的踏实感，只有你自己懂。",
            "别小看这份日复一日。",
            "你照顾身体，身体也会照顾你。",
            "完美收官，明天继续加油。"
    };

    /** 按日期取一条固定鼓励语，避免每次刷新都跳变 */
    private String encouragementForToday() {
        Calendar c = Calendar.getInstance();
        int seed = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
        int idx = Math.abs(seed) % ENCOURAGEMENTS.length;
        return ENCOURAGEMENTS[idx];
    }

    /** 单独刷新顶部摘要卡（点击已服用后立即调用，保证数字实时） */
    private void updateSummary(int total, int takenCount) {
        View root = getView();
        if (root == null) return;
        View summary = root.findViewById(R.id.today_summary);
        if (summary != null) summary.setVisibility(View.VISIBLE);

        TextView line1 = root.findViewById(R.id.summary_line1);
        TextView line2 = root.findViewById(R.id.summary_line2);
        RingProgressView ring = root.findViewById(R.id.summary_ring);

        boolean allDone = total > 0 && takenCount >= total;
        if (ring != null) {
            // 壁纸模式：未走完的一圈用半透明白，深色主题的 #38383A 在壁纸上是一圈黑
            boolean wp = new SettingsStore(requireContext()).isWallpaperMode();
            ring.setTrackColor(wp ? 0x33FFFFFF
                    : ContextCompat.getColor(requireContext(), R.color.progress_track));
            // 全部完成时环变绿，给一个「今天收工了」的仪式感
            ring.setProgressColor(ContextCompat.getColor(requireContext(),
                    allDone ? R.color.success : R.color.primary));
            ring.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
            ring.setProgress(total > 0 ? takenCount / (float) total : 0f);
            ring.setLabel(takenCount + "/" + total);
        }
        if (line1 != null) line1.setText("今日用药");
        if (line2 != null) {
            if (allDone) line2.setText(encouragementForToday());
            else line2.setText("还有 " + (total - takenCount) + " 项待服用");
        }
    }

    /** 重算当前页所有药卡的服用状态与摘要卡 */
    private void recalcAll() {
        View root = getView();
        if (root == null) return;
        Calendar c = Calendar.getInstance();
        LinearLayout list = root.findViewById(R.id.med_list);
        if (list == null) return;
        // 只数「药卡」，不数分隔线（hairline）。
        // 深浅色模式下药卡嵌套在「大块」容器里，需递归遍历。
        int[] count = new int[]{0};
        int[] takenCount = new int[]{0};
        collectAndUpdate(list, c, count, takenCount);
        updateSummary(count[0], takenCount[0]);
    }

    /** 递归遍历计数与更新，用数组回传 total/takenCount */
    private void collectAndUpdate(android.view.ViewGroup container, Calendar c, int[] count, int[] taken) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            Object tag = child.getTag();
            if (tag instanceof Long) {
                Medication m = findMed((Long) tag);
                if (m != null) {
                    count[0]++;
                    View takenBtn = child.findViewById(R.id.btn_taken);
                    boolean isTaken = history.isTaken(m.id,
                            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                            c.get(Calendar.DAY_OF_MONTH), m.hour, m.minute);
                    if (isTaken) taken[0]++;
                    updateTakenUi(child, isTaken, takenBtn);
                }
            } else if (child instanceof android.view.ViewGroup) {
                // 「大块」容器：递归进去找药卡
                collectAndUpdate((android.view.ViewGroup) child, c, count, taken);
            }
        }
    }

    private Medication findMed(long id) {
        for (Medication m : store.loadAll()) {
            if (m.id == id) return m;
        }
        return null;
    }

    private void updateTakenUi(View card, boolean taken, View takenBtn) {
        TextView name = card.findViewById(R.id.med_name);
        TextView time = card.findViewById(R.id.med_time);
        TextView dosage = card.findViewById(R.id.med_dosage);
        TextView repeat = card.findViewById(R.id.med_repeat);
        // 已服用/未服用都用黑字（用户要求：灰字看不清）。
        // 状态只靠右侧圆点区分：实心蓝+对勾=已服用，空心=未服用。
        name.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        time.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        if (dosage != null) dosage.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        if (repeat != null) repeat.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        name.setPaintFlags(name.getPaintFlags() & ~android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        dosage.setPaintFlags(dosage.getPaintFlags() & ~android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        boolean wp = new SettingsStore(requireContext()).isWallpaperMode();
        if (taken) {
            takenBtn.setBackgroundResource(wp
                    ? R.drawable.bg_check_done_wp : R.drawable.bg_check_done);
            if (takenBtn instanceof TextView) {
                ((TextView) takenBtn).setText("✓");
                // 壁纸模式下圆点是白底，勾用主题蓝；深色模式的深蓝底配蓝勾
                ((TextView) takenBtn).setTextColor(ContextCompat.getColor(
                        requireContext(), R.color.primary));
            }
        } else {
            takenBtn.setBackgroundResource(wp
                    ? R.drawable.bg_check_todo_wp : R.drawable.bg_check_todo);
            if (takenBtn instanceof TextView) ((TextView) takenBtn).setText("");
        }
    }
}
