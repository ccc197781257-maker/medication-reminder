package com.medreminder.app;

import android.os.Bundle;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * 更新日志：列出从 1.0.0 到当前版本的全部改动。
 * 每个版本一行，点击可展开 / 收起该版本的详细条目。
 */
public class ChangelogActivity extends AppCompatActivity {

    private LinearLayout container;
    private int expandedCount = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        applyThemeMode();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_changelog);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        container = findViewById(R.id.changelog_container);

        String currentVersion = currentVersionName();
        String raw = readAsset("changelog.json");
        if (raw == null) {
            ((TextView) findViewById(R.id.changelog_summary)).setText("更新日志数据缺失");
            return;
        }

        try {
            JSONArray arr = new JSONArray(raw);
            TextView count = findViewById(R.id.changelog_count);
            count.setText(arr.length() + " 个版本");

            TextView summary = findViewById(R.id.changelog_summary);
            String oldest = arr.getJSONObject(arr.length() - 1).optString("v", "1.0.0");
            summary.setText("从 " + oldest + " 到 " + currentVersion
                    + "，共 " + arr.length() + " 个版本。点任意版本可展开查看详细改动。");

            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                container.addView(buildCard(o, currentVersion, i == 0));
                if (i < arr.length() - 1) {
                    container.addView(buildDivider());
                }
            }
        } catch (Exception e) {
            ((TextView) findViewById(R.id.changelog_summary)).setText("更新日志解析失败");
        }
    }

    /** 一个版本块 */
    private View buildCard(JSONObject o, String currentVersion, boolean expandByDefault) {
        View card = LayoutInflater.from(this).inflate(R.layout.item_changelog, container, false);

        String version = o.optString("v", "");
        TextView tvVersion = card.findViewById(R.id.item_version);
        TextView tvBadge = card.findViewById(R.id.item_badge);
        TextView tvDate = card.findViewById(R.id.item_date);
        TextView tvSummary = card.findViewById(R.id.item_summary);
        ImageView arrow = card.findViewById(R.id.item_arrow);
        LinearLayout details = card.findViewById(R.id.item_details);

        tvVersion.setText("v" + version);
        tvDate.setText(o.optString("date", ""));

        if (version.equals(currentVersion)) {
            tvBadge.setVisibility(View.VISIBLE);
        }

        JSONArray changes = o.optJSONArray("changes");
        int n = changes == null ? 0 : changes.length();
        String first = n > 0 ? changes.optString(0, "") : "";

        // 折叠态：显示首条改动 + 剩余条数，展开后详情里会包含全部
        if (n > 1) {
            tvSummary.setText(first + "\n另有 " + (n - 1) + " 项改动，点击展开");
        } else {
            tvSummary.setText(first);
        }

        for (int i = 0; i < n; i++) {
            details.addView(buildDetailRow(changes.optString(i, "")));
        }

        arrow.setRotation(expandByDefault ? 90f : 0f);
        details.setVisibility(expandByDefault ? View.VISIBLE : View.GONE);
        tvSummary.setVisibility(expandByDefault ? View.GONE : View.VISIBLE);
        if (expandByDefault) expandedCount++;

        card.setOnClickListener(v -> {
            boolean expanding = details.getVisibility() != View.VISIBLE;
            TransitionManager.beginDelayedTransition(container, new AutoTransition());
            details.setVisibility(expanding ? View.VISIBLE : View.GONE);
            tvSummary.setVisibility(expanding ? View.GONE : View.VISIBLE);
            arrow.animate().rotation(expanding ? 90f : 0f).setDuration(180).start();
        });

        return card;
    }

    private View buildDetailRow(String text) {
        TextView tv = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(2);
        lp.bottomMargin = dp(2);
        tv.setLayoutParams(lp);
        tv.setText("·  " + text);
        tv.setTextSize(13f);
        tv.setTextColor(getColor(R.color.text_secondary));
        tv.setLineSpacing(dp(3), 1f);
        return tv;
    }

    private View buildDivider() {
        View line = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        line.setLayoutParams(lp);
        line.setBackgroundColor(getColor(R.color.divider));
        return line;
    }

    private void applyThemeMode() {
        int mode = new SettingsStore(this).getThemeMode();
        int nightMode;
        if (mode == 1) nightMode = AppCompatDelegate.MODE_NIGHT_NO;
        else if (mode == 2) nightMode = AppCompatDelegate.MODE_NIGHT_YES;
        else nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        AppCompatDelegate.setDefaultNightMode(nightMode);
    }

    private String currentVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private String readAsset(String name) {
        StringBuilder sb = new StringBuilder();
        InputStream is = null;
        BufferedReader br = null;
        try {
            is = getAssets().open(name);
            br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) {}
            try { if (is != null) is.close(); } catch (Exception ignored) {}
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
