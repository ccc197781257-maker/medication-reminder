package com.medreminder.app;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * 历史记录页。
 *
 * 原来是 LinearLayout 逐条 addView：一次要造几百个 View（含屏幕外的），
 * 而且每条记录都重新解析一遍用药 JSON，切页必然顿。
 * 现在改成 RecyclerView：只创建可见的十几条；用药列表在渲染前只读一次。
 */
public class HistoryFragment extends Fragment {

    private static final int T_HEADER = 0;
    private static final int T_DIVIDER = 1;
    private static final int T_ROW = 2;
    private static final int T_EMPTY = 3;

    /** 最大渲染条数，防止记录极多时列表对象本身过大 */
    private static final int MAX_ROWS = 500;

    private RecyclerView list;
    private Adapter adapter;
    private int lastRendered = -1;

    private final List<Item> items = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_history, parent, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        list = view.findViewById(R.id.history_list);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new Adapter();
        list.setAdapter(adapter);
        render();
    }

    @Override
    public void onResume() {
        super.onResume();
        // 数据没变就不重建
        if (lastRendered != DataVersion.get()) render();
    }

    private void render() {
        lastRendered = DataVersion.get();
        items.clear();

        SharedPreferences sp = requireContext()
                .getSharedPreferences("history", android.content.Context.MODE_PRIVATE);
        Map<String, ?> all = sp.getAll();

        TreeMap<String, List<String>> byDate = new TreeMap<>(Collections.reverseOrder());
        for (String key : all.keySet()) {
            if (key.length() < 10) continue;
            String date = key.substring(0, 10);
            if (!byDate.containsKey(date)) byDate.put(date, new ArrayList<String>());
            byDate.get(date).add(key);
        }

        if (byDate.isEmpty()) {
            items.add(new Item(T_EMPTY, getString(R.string.history_empty), null, null));
            adapter.notifyDataSetChanged();
            return;
        }

        // 只解析一次用药列表：原来是在每条记录里各解析一次，295 条就是 295 次
        List<Medication> meds = new MedStore(requireContext()).loadAll();
        HistoryStore hs = new HistoryStore(requireContext());

        int total = 0;
        boolean firstDate = true;
        for (Map.Entry<String, List<String>> e : byDate.entrySet()) {
            if (total >= MAX_ROWS) break;
            if (!firstDate) items.add(new Item(T_DIVIDER, null, null, null));
            firstDate = false;
            items.add(new Item(T_HEADER, formatDate(e.getKey()), null, null));

            List<String> keys = e.getValue();
            Collections.sort(keys, Collections.reverseOrder());
            for (String key : keys) {
                if (key.length() < 16) continue;
                String time = key.substring(11, 13) + ":" + key.substring(14, 16);
                java.util.Set<String> ids = sp.getStringSet(key, null);
                String names = namesOf(ids, hs, meds);
                String actual = actualOf(key, ids, hs);
                items.add(new Item(T_ROW, time, names,
                        actual != null ? (actual + " 服用") : "已服药"));
                total++;
                if (total >= MAX_ROWS) break;
            }
        }
        adapter.notifyDataSetChanged();
    }

    /** 一条列表数据：纯数据对象，不含 View */
    private static class Item {
        final int type;
        final String a;
        final String b;
        final String c;

        Item(int type, String a, String b, String c) {
            this.type = type;
            this.a = a;
            this.b = b;
            this.c = c;
        }
    }

    private class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        @Override
        public int getItemViewType(int position) {
            return items.get(position).type;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inf = LayoutInflater.from(parent.getContext());
            switch (viewType) {
                case T_HEADER:
                    return new HeaderVH(inf.inflate(R.layout.item_history_header, parent, false));
                case T_DIVIDER:
                    return new DividerVH(inf.inflate(R.layout.item_history_divider, parent, false));
                case T_EMPTY:
                    return new EmptyVH(inf.inflate(R.layout.item_history_empty, parent, false));
                default:
                    return new RowVH(inf.inflate(R.layout.item_history_row, parent, false));
            }
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Item it = items.get(position);
            if (holder instanceof HeaderVH) {
                ((HeaderVH) holder).text.setText(it.a);
            } else if (holder instanceof RowVH) {
                RowVH vh = (RowVH) holder;
                vh.time.setText(it.a);
                vh.name.setText(it.b == null ? "" : it.b);
                vh.status.setText(it.c);
            } else if (holder instanceof EmptyVH) {
                ((EmptyVH) holder).text.setText(it.a);
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private static class HeaderVH extends RecyclerView.ViewHolder {
        final TextView text;
        HeaderVH(View v) {
            super(v);
            text = v.findViewById(R.id.header_text);
        }
    }

    private static class DividerVH extends RecyclerView.ViewHolder {
        DividerVH(View v) {
            super(v);
        }
    }

    private static class EmptyVH extends RecyclerView.ViewHolder {
        final TextView text;
        EmptyVH(View v) {
            super(v);
            text = (TextView) v;
        }
    }

    private static class RowVH extends RecyclerView.ViewHolder {
        final TextView time, name, status;
        RowVH(View v) {
            super(v);
            time = v.findViewById(R.id.row_time);
            name = v.findViewById(R.id.row_name);
            status = v.findViewById(R.id.row_status);
        }
    }

    /**
     * 把该时间点记录的药品 id 集合翻译成药名。
     * 优先用历史里存的名字（药被删掉后仍能显示），其次查当前用药计划，
     * 都查不到才写「已删除」。
     */
    private String namesOf(java.util.Set<String> ids, HistoryStore hs, List<Medication> meds) {
        if (ids == null || ids.isEmpty()) return "";
        List<String> out = new ArrayList<>();
        for (String sid : ids) {
            long id;
            try {
                id = Long.parseLong(sid);
            } catch (NumberFormatException ex) {
                continue;
            }
            String name = hs.getName(id);
            if (!validName(name)) {
                name = null;
                for (Medication m : meds) {
                    if (m.id == id) {
                        name = m.name;
                        break;
                    }
                }
            }
            if (!validName(name)) name = "已删除";
            if (!out.contains(name)) out.add(name);
        }
        if (out.isEmpty()) return "";
        Collections.sort(out);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append("、");
            sb.append(out.get(i));
        }
        return sb.toString();
    }

    /**
     * 判断存下来的药名是否可用。
     * 旧版本曾把「，」这类标点误存成药名，必须挡掉。
     */
    private static boolean validName(String n) {
        if (n == null || n.isEmpty()) return false;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.isLetterOrDigit(c)) return true;
        }
        return false;
    }

    /** 该时间点「实际点击已服用」的时刻，格式 HH:mm；老记录没有就返回 null */
    private String actualOf(String key, java.util.Set<String> ids, HistoryStore hs) {
        try {
            long at = hs.getEarliestTakenAt(key, ids);
            if (at <= 0) return null;
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(at);
            return String.format(Locale.US, "%02d:%02d",
                    c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        } catch (Throwable ignored) {
            return null;
        }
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
}
