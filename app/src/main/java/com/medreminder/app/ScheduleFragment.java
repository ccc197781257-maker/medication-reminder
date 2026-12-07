package com.medreminder.app;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 安排页：列表 / 月历 双模式（由设置决定）。
 * 月历用 ViewPager2 实现左右滑动翻月；点日期只局部刷新，不重建整页。
 */
public class ScheduleFragment extends Fragment {

    private View listScroll, calendarRoot;
    private LinearLayout scheduleContainer, weekdayRow, dayDetailContainer;
    private TextView calTitle, calPrev, calNext;
    private ViewPager2 pager;

    private int mode;
    private Set<String> specialDows = new HashSet<>();

    /** 上次重建时的数据版本 / 视图模式 / 特殊星期，用来判断要不要重建 */
    private int lastRendered = -1;
    private int lastMode = -1;
    private Set<String> lastDows = null;

    // 月历：以「今天所在月」为基准页，页索引 = BASE_YEAR*12+BASE_MONTH + offset
    private static final int BASE = 1200;     // 基准页索引（今天）
    private int baseYear, baseMonth;          // 今天所在年月
    private int curIndex = BASE;              // 当前页索引
    private String selectedDate;              // yyyy-MM-dd

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_schedule, parent, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        listScroll = view.findViewById(R.id.list_scroll);
        calendarRoot = view.findViewById(R.id.calendar_root);
        scheduleContainer = view.findViewById(R.id.schedule_container);
        weekdayRow = view.findViewById(R.id.cal_weekdays);
        calTitle = view.findViewById(R.id.cal_title);
        calPrev = view.findViewById(R.id.cal_prev);
        calNext = view.findViewById(R.id.cal_next);
        pager = view.findViewById(R.id.calendar_pager);
        dayDetailContainer = view.findViewById(R.id.day_detail);

        SettingsStore s = new SettingsStore(requireContext());
        mode = s.getScheduleView();
        specialDows = s.getSpecialDows();

        Calendar now = Calendar.getInstance();
        baseYear = now.get(Calendar.YEAR);
        baseMonth = now.get(Calendar.MONTH); // 0-based
        selectedDate = ymd(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1,
                now.get(Calendar.DAY_OF_MONTH));

        buildWeekdayHeader();

        calPrev.setOnClickListener(v -> {
            int cur = pager.getCurrentItem();
            pager.setCurrentItem(cur - 1, true);
        });
        calNext.setOnClickListener(v -> {
            int cur = pager.getCurrentItem();
            pager.setCurrentItem(cur + 1, true);
        });

        pager.setAdapter(new MonthAdapter());
        pager.setCurrentItem(BASE, false);
        // 预加载相邻月，滑动更顺
        pager.setOffscreenPageLimit(1);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                curIndex = position;
                updateTitle(position);
            }
        });

        updateTitle(BASE);
        renderDetail();

        applyMode();

        // 首次已经建好了，记下状态，避免紧接着的 onResume 再整页重建一遍
        lastRendered = DataVersion.get();
        lastMode = mode;
        lastDows = specialDows;
    }

    @Override
    public void onResume() {
        super.onResume();
        SettingsStore s = new SettingsStore(requireContext());
        int m = s.getScheduleView();
        Set<String> dows = s.getSpecialDows();

        // 之前每次 onResume 都无条件重建：清空 pageCells、new 一个 MonthAdapter、
        // 重建整个 ViewPager2 —— 切到本页必然顿一下。
        // 数据、视图模式、特殊星期都没变，就什么都不做。
        boolean same = (lastRendered == DataVersion.get())
                && (lastMode == m)
                && (lastDows != null && lastDows.equals(dows));
        if (same) return;

        lastRendered = DataVersion.get();
        lastMode = m;
        lastDows = dows;

        mode = m;
        specialDows = dows;
        buildWeekdayHeader();
        applyMode();
        rebuildCalendar();
    }

    /**
     * 特殊星期或视图模式变化后，强制重建月历。
     * 只调 notifyDataSetChanged 不够：pageCells 里缓存的是旧格子的 View 引用，
     * 而 ViewPager2 的 offscreen 页面仍持有旧样式，必须整体重建适配器。
     */
    private void rebuildCalendar() {
        if (pager == null) return;
        int keepPage = pager.getCurrentItem();
        pageCells.clear();
        pager.setAdapter(new MonthAdapter());
        pager.setCurrentItem(keepPage, false);
        if (pager.getAdapter() != null) pager.getAdapter().notifyDataSetChanged();
    }

    private void applyMode() {
        boolean cal = (mode == 1);
        listScroll.setVisibility(cal ? View.GONE : View.VISIBLE);
        calendarRoot.setVisibility(cal ? View.VISIBLE : View.GONE);
        if (cal) {
            renderDetail();
        } else {
            renderList();
        }
    }

    // ==================== 星期列头 ====================

    private void buildWeekdayHeader() {
        weekdayRow.removeAllViews();
        String[] heads = {"日", "一", "二", "三", "四", "五", "六"};
        for (int c = 0; c < 7; c++) {
            int dow1 = (c == 0) ? 7 : c; // 1=周一 … 7=周日
            TextView tv = new TextView(requireContext());
            tv.setText(heads[c]);
            tv.setTextSize(12);
            tv.setGravity(Gravity.CENTER);
            boolean special = specialDows.contains(String.valueOf(dow1));
            if (special) {
                // 特殊标记日：蓝色 + 加粗。
                // 去掉了原来的底色方框——表头压在壁纸上时色块很突兀。
                tv.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary));
                tv.setTypeface(Typeface.DEFAULT_BOLD);
            } else {
                // 普通日与月份标题同色（黑/白随主题），不再用灰色
                tv.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(30), 1f);
            lp.setMargins(dp(1), 0, dp(1), 0);
            weekdayRow.addView(tv, lp);
        }
    }

    // ==================== 月份标题 ====================

    private void updateTitle(int index) {
        int[] ym = yearMonthOf(baseYear * 12 + baseMonth + (index - BASE));
        int y = ym[0], m = ym[1] + 1;
        if (y == baseYear) calTitle.setText(m + "月");
        else calTitle.setText(y + "年" + m + "月");
    }

    /** 由「月序数」推年月（正确处理负数） */
    private static int[] yearMonthOf(int totalMonths) {
        int y = Math.floorDiv(totalMonths, 12);
        int m = Math.floorMod(totalMonths, 12);
        return new int[]{y, m};
    }

    // ==================== 列表模式 ====================

    private void renderList() {
        scheduleContainer.removeAllViews();
        MedStore store = new MedStore(requireContext());
        Calendar today = Calendar.getInstance();
        boolean any = false;
        String[] weekNames = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};

        for (int i = 0; i < 7; i++) {
            Calendar day = (Calendar) today.clone();
            day.add(Calendar.DAY_OF_MONTH, i);
            int dow = day.get(Calendar.DAY_OF_WEEK) - 1;

            List<Medication> meds = store.medsForDay(dow);
            java.util.Collections.sort(meds, (a, b) ->
                    (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute));
            if (meds.isEmpty()) continue;
            any = true;

            String label;
            if (i == 0) label = "今天";
            else if (i == 1) label = "明天";
            else label = (day.get(Calendar.MONTH) + 1) + "月" + day.get(Calendar.DAY_OF_MONTH) + "日";

            // 特殊标记日：表头用主色 + 星标，与日历格子保持一致的视觉语言
            int dow1 = (dow == 0) ? 7 : dow;   // 1=周一 … 7=周日
            boolean special = specialDows.contains(String.valueOf(dow1));
            String headText = label + " · " + weekNames[dow];
            if (special) headText = "★ " + headText;
            TextView head = sectionHeader(headText);
            if (special) {
                head.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary));
            }
            scheduleContainer.addView(head);

            for (Medication m : meds) {
                View card = getLayoutInflater().inflate(R.layout.item_schedule, scheduleContainer, false);
                ((TextView) card.findViewById(R.id.sched_time)).setText(m.timeString());
                ((TextView) card.findViewById(R.id.sched_name)).setText(m.name);
                ((TextView) card.findViewById(R.id.sched_dosage)).setText(
                        m.dosage != null && !m.dosage.isEmpty() ? m.dosage : "");
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(7);
                scheduleContainer.addView(card, lp);
            }
        }
        if (!any) scheduleContainer.addView(emptyView(R.string.schedule_empty));
    }

    // ==================== 明细区 ====================

    private void renderDetail() {
        dayDetailContainer.removeAllViews();
        MedStore store = new MedStore(requireContext());

        Calendar sel = Calendar.getInstance();
        sel.set(Integer.parseInt(selectedDate.substring(0, 4)),
                Integer.parseInt(selectedDate.substring(5, 7)) - 1,
                Integer.parseInt(selectedDate.substring(8, 10)));
        int dow = sel.get(Calendar.DAY_OF_WEEK) - 1;
        int dow1 = (dow == 0) ? 7 : dow;

        List<Medication> meds = store.medsForDay(dow);
        java.util.Collections.sort(meds, (a, b) ->
                (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute));

        boolean special = specialDows.contains(String.valueOf(dow1));
        String headText = formatDate(selectedDate) + " · " + meds.size() + " 项安排";
        if (special) headText = "★ " + headText + "（特殊日）";
        TextView head = sectionHeader(headText);
        if (special) head.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary));
        dayDetailContainer.addView(head);
        if (meds.isEmpty()) {
            dayDetailContainer.addView(plainRow("这一天没有用药安排"));
        } else {
            HistoryStore hs = new HistoryStore(requireContext());
            boolean isToday = selectedDate.equals(todayYmd());
            for (Medication m : meds) {
                String t = String.format(java.util.Locale.US, "%02d:%02d", m.hour, m.minute);
                String info = m.name
                        + (m.dosage != null && !m.dosage.isEmpty() ? " · " + m.dosage : "");
                // 今天的安排与今日页同步：已服用的画删除线（横线）
                boolean taken = false;
                if (isToday) {
                    Calendar cc = Calendar.getInstance();
                    taken = hs.isTaken(m.id, cc.get(Calendar.YEAR),
                            cc.get(Calendar.MONTH) + 1, cc.get(Calendar.DAY_OF_MONTH),
                            m.hour, m.minute);
                }
                dayDetailContainer.addView(detailRow(t, info, taken));
            }
        }
    }

    // ==================== 月历分页适配器 ====================

    // 每页缓存的「日期格子」引用，用于点选时局部更新高亮、不重建整页
    private final java.util.HashMap<Integer, java.util.List<CellRef>> pageCells = new java.util.HashMap<>();

    private static class CellRef {
        final String ymd;
        final TextView tv;
        CellRef(String ymd, TextView tv) { this.ymd = ymd; this.tv = tv; }
    }

    private class MonthAdapter extends RecyclerView.Adapter<MonthAdapter.Holder> {

        class Holder extends RecyclerView.ViewHolder {
            LinearLayout grid;
            Holder(View v) { super(v); grid = (LinearLayout) v; }
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout grid = new LinearLayout(parent.getContext());
            grid.setOrientation(LinearLayout.VERTICAL);
            // ViewPager2 要求页面必须 match_parent，否则渲染时直接崩溃
            grid.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return new Holder(grid);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            h.grid.removeAllViews();
            int[] ym = yearMonthOf(baseYear * 12 + baseMonth + (position - BASE));
            int year = ym[0], month = ym[1]; // month 0-based

            Calendar first = Calendar.getInstance();
            first.set(year, month, 1);
            int firstDow = first.get(Calendar.DAY_OF_WEEK) - 1; // 0=周日
            int daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH);

            Calendar today = Calendar.getInstance();
            java.util.List<CellRef> cells = new java.util.ArrayList<>();
            // 同一 position 可能被 RecyclerView 复用重绑，先清掉该页旧引用，避免样式串页
            pageCells.remove(position);
            pageCells.put(position, cells);

            // 固定 6 行 × 7 列 = 42 格，跨月日期照常渲染（浅色）
            for (int row = 0; row < 6; row++) {
                LinearLayout r = new LinearLayout(requireContext());
                r.setOrientation(LinearLayout.HORIZONTAL);
                h.grid.addView(r, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));

                for (int col = 0; col < 7; col++) {
                    int dayNum = row * 7 + col - firstDow + 1;
                    // 连续日期：跨月部分显示上/下月日期（浅色）
                    boolean inMonth = dayNum >= 1 && dayNum <= daysInMonth;

                    Calendar cell = Calendar.getInstance();
                    cell.set(year, month, 1);
                    cell.add(Calendar.DAY_OF_MONTH, dayNum - 1);
                    int cy = cell.get(Calendar.YEAR);
                    int cm = cell.get(Calendar.MONTH) + 1;
                    int cd = cell.get(Calendar.DAY_OF_MONTH);
                    final String cellYmd = ymd(cy, cm, cd);

                    boolean isSel = cellYmd.equals(selectedDate);
                    boolean isToday = cy == today.get(Calendar.YEAR)
                            && cm == today.get(Calendar.MONTH) + 1
                            && cd == today.get(Calendar.DAY_OF_MONTH);
                    int dow1 = (cell.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY)
                            ? 7 : cell.get(Calendar.DAY_OF_WEEK) - 1;
                    boolean special = specialDows.contains(String.valueOf(dow1));

                    final TextView dayTv = new TextView(requireContext());
                    dayTv.setText(String.valueOf(cd));
                    dayTv.setTextSize(15);
                    dayTv.setGravity(Gravity.CENTER);

                    applyCellStyle(dayTv, isSel, inMonth, isToday, special);
                    cells.add(new CellRef(cellYmd, dayTv));

                    // 外层等宽等高容器，保证数字严格居中
                    LinearLayout cellBox = new LinearLayout(requireContext());
                    cellBox.setGravity(Gravity.CENTER);
                    cellBox.addView(dayTv, new LinearLayout.LayoutParams(dp(32), dp(32)));
                    cellBox.setOnClickListener(v -> {
                        selectedDate = cellYmd;
                        refreshSelection();
                        renderDetail();
                    });
                    r.addView(cellBox, new LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
                }
            }
        }

        @Override
        public int getItemCount() {
            return BASE * 2; // 前后各约 100 年，足够滑
        }
    }

    /** 应用单个日期格子的颜色/背景样式 */
    private void applyCellStyle(TextView dayTv, boolean isSel, boolean inMonth,
                                boolean isToday, boolean special) {
        int color;
        if (isSel) {
            color = ContextCompat.getColor(requireContext(), R.color.surface);
        } else if (!inMonth) {
            color = ContextCompat.getColor(requireContext(), R.color.text_hint); // 跨月浅色
        } else if (isToday || special) {
            color = ContextCompat.getColor(requireContext(), R.color.primary);
        } else {
            color = ContextCompat.getColor(requireContext(), R.color.text_primary);
        }
        dayTv.setTextColor(color);

        // 加粗：今天与特殊标记日都加粗，普通日保持常规
        if (!isSel && (isToday || special)) {
            dayTv.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            dayTv.setTypeface(Typeface.DEFAULT);
        }

        // 背景：只保留「选中 = 实心蓝圆」。
        // 特殊标记日的小圆点已去掉（用户要求），仅靠数字变蓝+加粗区分。
        if (isSel) {
            dayTv.setBackgroundResource(R.drawable.bg_circle_primary);
        } else {
            dayTv.setBackground(null);
        }
    }

    /** 点选日期后：仅刷新各页已缓存的格子样式，不触发 RecyclerView 重建 */
    private void refreshSelection() {
        for (java.util.Map.Entry<Integer, java.util.List<CellRef>> e : pageCells.entrySet()) {
            for (CellRef ref : e.getValue()) {
                String[] p = ref.ymd.split("-");
                int y = Integer.parseInt(p[0]);
                int m = Integer.parseInt(p[1]);
                int d = Integer.parseInt(p[2]);
                boolean inMonth = true; // 下面按格子是否在当前月判断
                // 判断该格子是否属于其所在页的当前月
                int[] ym = yearMonthOf(baseYear * 12 + baseMonth + (e.getKey() - BASE));
                int pageYear = ym[0], pageMonth = ym[1];
                inMonth = (y == pageYear && m == pageMonth + 1);

                boolean isSel = ref.ymd.equals(selectedDate);
                Calendar today = Calendar.getInstance();
                boolean isToday = y == today.get(Calendar.YEAR)
                        && m == today.get(Calendar.MONTH) + 1
                        && d == today.get(Calendar.DAY_OF_MONTH);
                int dow = 0;
                try {
                    Calendar c = Calendar.getInstance();
                    c.set(y, m - 1, d);
                    dow = (c.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY)
                            ? 7 : c.get(Calendar.DAY_OF_WEEK) - 1;
                } catch (Exception ignored) {}
                boolean special = specialDows.contains(String.valueOf(dow));
                applyCellStyle(ref.tv, isSel, inMonth, isToday, special);
            }
        }
    }

    // ==================== 公共小部件 ====================

    private TextView sectionHeader(String text) {
        TextView h = new TextView(requireContext());
        h.setText(text);
        h.setTextSize(13);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
        h.setPadding(dp(4), dp(18), dp(4), dp(8));
        return h;
    }

    private TextView listRow(String text) {
        TextView r = new TextView(requireContext());
        r.setText(text);
        r.setTextSize(15);
        r.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        r.setPadding(dp(14), dp(11), dp(14), dp(11));
        r.setBackgroundResource(R.drawable.bg_card);
        r.setShadowLayer(3, 0, 0, 0x33FFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(7);
        r.setLayoutParams(lp);
        return r;
    }

    /** 明细行：圆点 + 固定宽度等宽时间 + 药名，保证多行时间严格对齐。
     *  已服用的（taken=true）给药名画删除线，与今日页状态同步。 */
    private LinearLayout detailRow(String time, String info, boolean taken) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(11), dp(14), dp(11));

        TextView dot = new TextView(requireContext());
        dot.setText("●");
        dot.setTextSize(12);
        dot.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary));
        row.addView(dot);

        TextView tv = new TextView(requireContext());
        tv.setText(time);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary));
        tv.setIncludeFontPadding(false);
        tv.setFontFeatureSettings("tnum"); // 等宽数字
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                dp(56), LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.setMarginStart(dp(8));
        row.addView(tv, tlp);

        TextView infoTv = new TextView(requireContext());
        infoTv.setText(info);
        infoTv.setTextSize(15);
        infoTv.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        if (taken) {
            // 已服用：画删除线（横线）
            infoTv.setPaintFlags(infoTv.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        }
        row.addView(infoTv, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(7);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView plainRow(String text) {
        TextView r = new TextView(requireContext());
        r.setText(text);
        r.setTextSize(14);
        r.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_hint));
        r.setPadding(dp(4), dp(6), dp(4), dp(6));
        return r;
    }

    private TextView emptyView(int res) {
        TextView e = new TextView(requireContext());
        e.setText(res);
        e.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_hint));
        e.setTextSize(16);
        e.setPadding(0, dp(80), 0, dp(80));
        e.setGravity(Gravity.CENTER);
        return e;
    }

    private String ymd(int y, int m, int d) {
        return String.format(java.util.Locale.US, "%04d-%02d-%02d", y, m, d);
    }

    /** 今天的 yyyy-MM-dd */
    private String todayYmd() {
        Calendar c = Calendar.getInstance();
        return ymd(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    private String formatDate(String ymdStr) {
        try {
            int y = Integer.parseInt(ymdStr.substring(0, 4));
            int m = Integer.parseInt(ymdStr.substring(5, 7));
            int d = Integer.parseInt(ymdStr.substring(8, 10));
            Calendar c = Calendar.getInstance();
            c.set(y, m - 1, d);
            String[] weeks = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
            return m + "月" + d + "日 · " + weeks[c.get(Calendar.DAY_OF_WEEK) - 1];
        } catch (Exception e) {
            return ymdStr;
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
