package com.medreminder.app;

import android.content.DialogInterface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

/** 设置 Fragment：紧凑卡片式 + 全部功能 */
public class SettingsFragment extends Fragment {

    private SettingsStore settings;
    private TextView valSnooze, valRepeat, valTheme, valIcon, valNavStyle, valScheduleView, valSpecial, valNavShape, valWallpaper, valDelete, valThirdTab, valAlarmSound;

    private static final int[] SNOOZE_OPTS = {5, 10, 15, 30};
    private static final String[] NAV_STYLES = {"无背景", "纯色", "玻璃（模拟）", "玻璃（模糊）"};
    private static final String[] THEME_NAMES = {"跟随系统", "浅色", "深色", "壁纸模式"};
    private static final String[] SCHEDULE_VIEWS = {"列表", "周历"};
    private static final String[] THIRD_TABS = {"历史", "统计"};
    private static final String[] DOW_NAMES = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
    private static final String[] NAV_SHAPES = {"圆形", "方形"};

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, parent, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        settings = new SettingsStore(requireContext());

        valSnooze = view.findViewById(R.id.val_snooze);
        valRepeat = view.findViewById(R.id.val_repeat);
        valTheme = view.findViewById(R.id.val_theme);
        valIcon = view.findViewById(R.id.val_icon);
        valNavStyle = view.findViewById(R.id.val_navstyle);
        valScheduleView = view.findViewById(R.id.val_scheduleview);
        valThirdTab = view.findViewById(R.id.val_thirdtab);
        valAlarmSound = view.findViewById(R.id.val_alarmsound);
        valSpecial = view.findViewById(R.id.val_special);
        valNavShape = view.findViewById(R.id.val_navshape);
        valWallpaper = view.findViewById(R.id.val_wallpaper);
        valDelete = view.findViewById(R.id.val_delete);

        // 动态读取真实版本号
        TextView valVersion = view.findViewById(R.id.val_version);
        try {
            String vn = requireContext().getPackageManager()
                    .getPackageInfo(requireContext().getPackageName(), 0).versionName;
            valVersion.setText(vn);
        } catch (Exception ignored) {
            valVersion.setText("1.8.0");
        }

        // ---- 版本 / 更新日志：点进去看全部版本改动 ----
        TextView valChangelog = view.findViewById(R.id.val_changelog);
        int verCount = countChangelogVersions();
        valChangelog.setText(verCount > 0 ? ("共 " + verCount + " 个版本") : "查看");
        view.findViewById(R.id.row_version).setOnClickListener(v ->
                startActivity(new android.content.Intent(requireContext(), ChangelogActivity.class)));
        view.findViewById(R.id.row_changelog).setOnClickListener(v ->
                startActivity(new android.content.Intent(requireContext(), ChangelogActivity.class)));

        // ---- 添加用药 ----
        view.findViewById(R.id.row_add).setOnClickListener(v -> {
            android.content.Intent i = new android.content.Intent(requireContext(), EditActivity.class);
            i.putExtra("mode", "add");
            startActivity(i);
        });

        // ---- 删除用药 ----
        view.findViewById(R.id.row_delete).setOnClickListener(v -> showDeletePicker());

        // ---- 稍后提醒间隔 ----
        view.findViewById(R.id.row_snooze).setOnClickListener(v -> {
            String[] items = new String[SNOOZE_OPTS.length];
            for (int i = 0; i < SNOOZE_OPTS.length; i++) items[i] = SNOOZE_OPTS[i] + " 分钟";
            showChoice("稍后提醒间隔", items, indexOf(SNOOZE_OPTS, settings.getSnoozeMinutes()), which -> {
                settings.setSnoozeMinutes(SNOOZE_OPTS[which]);
                refreshValues();
            });
        });

        // ---- 重复提醒间隔 ----
        view.findViewById(R.id.row_repeat).setOnClickListener(v -> {
            String[] items = new String[SNOOZE_OPTS.length];
            for (int i = 0; i < SNOOZE_OPTS.length; i++) items[i] = SNOOZE_OPTS[i] + " 分钟";
            showChoice("重复提醒间隔", items, indexOf(SNOOZE_OPTS, settings.getRepeatMinutes()), which -> {
                settings.setRepeatMinutes(SNOOZE_OPTS[which]);
                refreshValues();
            });
        });

        // 超时升级为全屏闹钟：计划时间过去多少分钟仍未服用，就从普通通知升格为占屏响铃
        view.findViewById(R.id.row_escalate).setOnClickListener(v -> {
            final int[] OPTS = {0, 5, 10, 15, 20, 30};
            String[] items = {"关闭", "5 分钟", "10 分钟", "15 分钟", "20 分钟", "30 分钟"};
            int cur = settings.getEscalateMinutes();
            int idx = 2;
            for (int i = 0; i < OPTS.length; i++) if (OPTS[i] == cur) idx = i;
            showChoice("超时升级全屏闹钟", items, idx, which -> {
                settings.setEscalateMinutes(OPTS[which]);
                refreshValues();
            });
        });

        // 全屏响铃音：交给系统铃声选择器，类型限定为「闹钟」
        view.findViewById(R.id.row_alarmsound).setOnClickListener(v -> pickAlarmSound());

        // ---- 主题模式 ----
        view.findViewById(R.id.row_theme).setOnClickListener(v ->
                showChoice("主题模式", THEME_NAMES, settings.getThemeMode(), which -> {
                    settings.setThemeMode(which);
                    refreshValues();
                    if (which == 3 && !WallpaperManager.hasCustom(requireContext())) {
                        android.widget.Toast.makeText(requireContext(),
                                "壁纸模式需先在「应用壁纸」里选一张图片，否则只有默认底色",
                                android.widget.Toast.LENGTH_LONG).show();
                    }
                    // 触发重建以应用主题
                    requireActivity().recreate();
                }));

        // ---- 应用图标 ----
        view.findViewById(R.id.row_icon).setOnClickListener(v -> showIconPicker());

        // ---- 应用壁纸 ----
        view.findViewById(R.id.row_wallpaper).setOnClickListener(v -> showWallpaperPicker());

        // ---- 导航栏样式 ----
        view.findViewById(R.id.row_navstyle).setOnClickListener(v ->
                showChoice("导航栏样式", NAV_STYLES, settings.getNavStyle(), which -> {
                    settings.setNavStyle(which);
                    refreshValues();
                }));

        // ---- 选中底色形状（圆/方） ----
        view.findViewById(R.id.row_navshape).setOnClickListener(v ->
                showChoice("选中底色形状", NAV_SHAPES, settings.getNavShape(), which -> {
                    settings.setNavShape(which);
                    refreshValues();
                    notifyMainChanged();
                }));

        // ---- 安排页视图（列表/周历） ----
        view.findViewById(R.id.row_scheduleview).setOnClickListener(v ->
                showChoice("安排页视图", SCHEDULE_VIEWS, settings.getScheduleView(), which -> {
                    settings.setScheduleView(which);
                    refreshValues();
                }));

        // ---- 第三个标签页（历史/统计） ----
        view.findViewById(R.id.row_thirdtab).setOnClickListener(v ->
                showChoice("第三个标签页", THIRD_TABS, settings.getThirdTab(), which -> {
                    settings.setThirdTab(which);
                    refreshValues();
                    // 重建 Activity 让底栏图标/文字与页面同步切换
                    requireActivity().recreate();
                }));

        // ---- 特殊标记星期（多选） ----
        view.findViewById(R.id.row_special).setOnClickListener(v -> showSpecialPicker());

        // ---- 沉浸式开关 ----
        SwitchCompat swImm = view.findViewById(R.id.sw_immersive);
        swImm.setChecked(settings.isImmersive());
        swImm.setOnCheckedChangeListener((b, c) -> {
            settings.setImmersive(c);
            requireActivity().recreate();
        });

        // ---- 首页显示药片图标开关 ----
        SwitchCompat swShowIcon = view.findViewById(R.id.sw_show_med_icon);
        swShowIcon.setChecked(settings.isShowMedIcon());
        swShowIcon.setOnCheckedChangeListener((b, c) -> {
            settings.setShowMedIcon(c);
            requireActivity().recreate();
        });

        // ---- 特殊日期前夜提醒 ----
        SwitchCompat swSpecialReminder = view.findViewById(R.id.sw_special_reminder);
        swSpecialReminder.setChecked(settings.isSpecialReminderOn());
        swSpecialReminder.setOnCheckedChangeListener((b, c) -> {
            settings.setSpecialReminderOn(c);
            new AlarmScheduler(requireContext()).scheduleSpecialReminder();
            refreshValues();
        });

        view.findViewById(R.id.row_special_time).setOnClickListener(v -> {
            new android.app.TimePickerDialog(requireContext(),
                    (tp, hh, mm) -> {
                        settings.setSpecialReminderTime(hh, mm);
                        // 立即按新时间重排，不用等下次启动
                        new AlarmScheduler(requireContext()).scheduleSpecialReminder();
                        refreshValues();
                    },
                    settings.getSpecialReminderHour(),
                    settings.getSpecialReminderMinute(),
                    true).show();
        });

        // ---- 底栏 Tab 开关 ----
        bindTab(view.findViewById(R.id.sw_today), "today");        bindTab(view.findViewById(R.id.sw_schedule), "schedule");
        bindTab(view.findViewById(R.id.sw_history), "history");
        bindTab(view.findViewById(R.id.sw_settings), "settings");

        // 壁纸模式：设置页不画分隔横线。
        // 主题里已把 dividerColor 设成透明，但透明仍占 1dp 空隙；
        // 这里直接 GONE，壁纸最干净。
        if (settings.isWallpaperMode()) {
            hideDividers(view);
        }

        refreshValues();
    }

    /** 递归隐藏设置页的分隔横线（壁纸模式专用） */
    private void hideDividers(View root) {
        if (!(root instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if ("setting_divider".equals(child.getTag())) {
                child.setVisibility(View.GONE);
            } else {
                hideDividers(child);
            }
        }
    }

    private void bindTab(SwitchCompat sw, String key) {
        sw.setChecked(settings.isTabVisible(key));
        sw.setOnCheckedChangeListener((b, c) -> {
            settings.setTabVisible(key, c);
            notifyMainChanged();
        });
    }

    /** 改动后立即通知主界面刷新（底栏可见性/形状等） */
    private void notifyMainChanged() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).refreshNavFromSettings();
        }
    }

    private void refreshValues() {
        valSnooze.setText(settings.getSnoozeMinutes() + " 分钟");
        valRepeat.setText(settings.getRepeatMinutes() + " 分钟");

        TextView valEscalate = getView() == null ? null : getView().findViewById(R.id.val_escalate);
        if (valEscalate != null) {
            int esc = settings.getEscalateMinutes();
            valEscalate.setText(esc > 0 ? (esc + " 分钟") : "关闭");
        }

        if (valAlarmSound != null) {
            String u = settings.getAlarmSoundUri();
            String title = null;
            if (u != null && !u.isEmpty()) {
                try {
                    android.media.Ringtone r = android.media.RingtoneManager.getRingtone(
                            requireContext(), android.net.Uri.parse(u));
                    if (r != null) title = r.getTitle(requireContext());
                } catch (Throwable ignored) {
                }
            }
            valAlarmSound.setText(title == null ? "系统默认" : title);
        }
        int tm = settings.getThemeMode();
        valTheme.setText(THEME_NAMES[Math.max(0, Math.min(THEME_NAMES.length - 1, tm))]);
        int iv = settings.getIconVariant();
        valIcon.setText(CustomIconManager.hasCustom(requireContext())
                ? "自定义图片"
                : IconSwitcher.NAMES[Math.max(0, Math.min(IconSwitcher.count() - 1, iv))]);
        valWallpaper.setText(WallpaperManager.hasCustom(requireContext()) ? "已设置" : "默认");
        int medCount = new MedStore(requireContext()).loadAll().size();
        if (valDelete != null) valDelete.setText(medCount == 0 ? "暂无" : medCount + " 项");
        int ns = settings.getNavStyle();
        valNavStyle.setText(NAV_STYLES[Math.max(0, Math.min(3, ns))]);
        int sv = settings.getScheduleView();
        valScheduleView.setText(SCHEDULE_VIEWS[Math.max(0, Math.min(1, sv))]);
        valThirdTab.setText(THIRD_TABS[Math.max(0, Math.min(1, settings.getThirdTab()))]);
        valSpecial.setText(specialText(settings.getSpecialDows()));
        int nshape = settings.getNavShape();
        valNavShape.setText(NAV_SHAPES[Math.max(0, Math.min(1, nshape))]);
        if (getView() != null) {
            TextView vst = getView().findViewById(R.id.val_special_time);
            if (vst != null) {
                vst.setText(String.format(java.util.Locale.US, "%02d:%02d",
                        settings.getSpecialReminderHour(), settings.getSpecialReminderMinute()));
            }
            SwitchCompat sw = getView().findViewById(R.id.sw_special_reminder);
            if (sw != null && sw.isChecked() != settings.isSpecialReminderOn()) {
                sw.setChecked(settings.isSpecialReminderOn());
            }
        }
    }

    /** Set{"3","6"} → "周三、周六" */
    private String specialText(java.util.Set<String> dows) {
        if (dows.isEmpty()) return "无";
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 7; i++) {
            if (dows.contains(String.valueOf(i))) {
                if (sb.length() > 0) sb.append("、");
                sb.append(DOW_NAMES[i - 1]);
            }
        }
        return sb.toString();
    }

    /**
     * 应用壁纸。
     *
     * 上方是 4 个**可自定义的预设槽**（缩略图 + 名称）：
     *   点按有图 = 应用；点按空格 = 从相册选图存进该槽
     *   长按     = 重命名 / 替换图片 / 清空
     * 底部三个按钮：从相册直接选图应用 / 恢复默认 / 关闭。
     */
    private void showWallpaperPicker() {
        final android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return WallpaperManager.PRESET_COUNT; }
            @Override public Object getItem(int i) { return i; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, android.view.ViewGroup parent) {
                if (cv == null) {
                    cv = android.view.LayoutInflater.from(requireContext())
                            .inflate(R.layout.item_wallpaper_preset, parent, false);
                }
                android.widget.ImageView thumb = cv.findViewById(R.id.wp_thumb);
                android.widget.TextView name = cv.findViewById(R.id.wp_name);
                android.widget.TextView state = cv.findViewById(R.id.wp_state);
                android.graphics.Bitmap bmp =
                        WallpaperManager.loadPresetThumb(requireContext(), i);
                if (bmp != null) {
                    thumb.setImageBitmap(bmp);
                    state.setText("点按应用 · 长按管理");
                } else {
                    thumb.setImageDrawable(null);
                    state.setText("点按从相册添加");
                }
                name.setText(WallpaperManager.presetName(requireContext(), i));
                return cv;
            }
        };

        // 自定义布局：列表高度固定，底部按钮单独一行，按钮不会再被挤掉
        View content = android.view.LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_wallpaper, null, false);
        android.widget.ListView list = content.findViewById(R.id.wp_list);
        list.setAdapter(adapter);

        final androidx.appcompat.app.AlertDialog dlg =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                        .setView(content)
                        .create();
        dlg.show();

        list.setOnItemClickListener((p, v, pos, id) -> {
            dlg.dismiss();
            if (WallpaperManager.hasPreset(requireContext(), pos)) {
                if (WallpaperManager.applyPreset(requireContext(), pos)) {
                    refreshValues();
                    applyWallpaperNow();
                    toast("已应用「" + WallpaperManager.presetName(requireContext(), pos) + "」");
                } else {
                    toast("应用失败，请重新选择图片");
                }
            } else {
                pendingPreset = pos;
                pickImage(REQ_PICK_PRESET);
            }
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            dlg.dismiss();
            presetActions(pos);
            return true;
        });

        content.findViewById(R.id.btn_wp_album).setOnClickListener(v -> {
            dlg.dismiss();
            pickImage(REQ_PICK_IMAGE);
        });
        content.findViewById(R.id.btn_wp_restore).setOnClickListener(v -> {
            dlg.dismiss();
            WallpaperManager.clear(requireContext());
            refreshValues();
            applyWallpaperNow();
            toast("已恢复默认背景");
        });
        content.findViewById(R.id.btn_wp_cancel).setOnClickListener(v -> dlg.dismiss());
    }

    /** 预设槽的长按操作 */
    private void presetActions(int i) {
        boolean has = WallpaperManager.hasPreset(requireContext(), i);
        java.util.ArrayList<String> ops = new java.util.ArrayList<>();
        ops.add("重命名");
        ops.add(has ? "替换图片" : "选择图片");
        if (has) ops.add("清空");
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle(WallpaperManager.presetName(requireContext(), i))
                .setItems(ops.toArray(new String[0]), (d, w) -> {
                    String op = ops.get(w);
                    if ("重命名".equals(op)) {
                        renamePreset(i);
                    } else if ("清空".equals(op)) {
                        WallpaperManager.deletePreset(requireContext(), i);
                        showWallpaperPicker();
                    } else {
                        pendingPreset = i;
                        pickImage(REQ_PICK_PRESET);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 给预设改名 */
    private void renamePreset(int i) {
        android.widget.EditText et = new android.widget.EditText(requireContext());
        et.setText(WallpaperManager.presetName(requireContext(), i));
        et.setSelection(et.getText().length());
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("预设名称")
                .setView(et)
                .setPositiveButton(R.string.save, (d, w) -> {
                    WallpaperManager.setPresetName(requireContext(), i, et.getText().toString());
                    showWallpaperPicker();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void toast(String s) {
        android.widget.Toast.makeText(requireContext(), s,
                android.widget.Toast.LENGTH_SHORT).show();
    }

    /** 打开系统铃声选择器，只列闹钟类铃声 */
    private void pickAlarmSound() {
        android.content.Intent i = new android.content.Intent(
                android.media.RingtoneManager.ACTION_RINGTONE_PICKER);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,
                android.media.RingtoneManager.TYPE_ALARM);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false);
        String cur = settings.getAlarmSoundUri();
        android.net.Uri curUri = (cur == null || cur.isEmpty())
                ? android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
                : android.net.Uri.parse(cur);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, curUri);
        try {
            startActivityForResult(i, REQ_PICK_ALARM_SOUND);
        } catch (Throwable t) {
            toast("打不开铃声选择器");
        }
    }

    private void pickImage() { pickImage(REQ_PICK_IMAGE); }

    private void pickImage(int req) {
        android.content.Intent i = new android.content.Intent(
                android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, req);
        } catch (Throwable t) {
            toast("无法打开相册");
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != android.app.Activity.RESULT_OK) return;

        // 铃声选择器的结果放在 EXTRA_RINGTONE_PICKED_URI，data.getData() 是空的，
        // 所以必须放在下面那个通用判空之前处理。
        if (requestCode == REQ_PICK_ALARM_SOUND) {
            android.net.Uri picked = (data == null) ? null
                    : data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            if (picked != null) {
                try {
                    requireContext().getContentResolver().takePersistableUriPermission(
                            picked, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Throwable ignored) {
                }
                settings.setAlarmSoundUri(picked.toString());
            }
            refreshValues();
            return;
        }

        if (data == null || data.getData() == null) return;

        if (requestCode == REQ_PICK_IMAGE) {
            boolean ok = WallpaperManager.importFrom(requireContext(), data.getData());
            refreshValues();
            if (ok) {
                applyWallpaperNow();
                toast("壁纸已设置");
            } else {
                toast("设置失败，请换一张图片试试");
            }
            return;
        }

        // 选图存进指定预设槽；成功后直接应用，并回到预设列表
        if (requestCode == REQ_PICK_PRESET) {
            int slot = pendingPreset;
            pendingPreset = -1;
            if (slot < 0) return;
            boolean ok = WallpaperManager.importPresetFrom(requireContext(), slot, data.getData());
            if (ok) {
                WallpaperManager.applyPreset(requireContext(), slot);
                refreshValues();
                applyWallpaperNow();
                toast("已存入「" + WallpaperManager.presetName(requireContext(), slot) + "」并应用");
            } else {
                toast("保存失败，请换一张图片试试");
            }
            showWallpaperPicker();
            return;
        }

        if (requestCode == REQ_PICK_ICON) {
            boolean ok = CustomIconManager.importFrom(requireContext(), data.getData());
            refreshValues();
            if (!ok) {
                android.widget.Toast.makeText(requireContext(),
                        "图片读取失败，请换一张试试", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if (!CustomIconManager.canPinShortcut(requireContext())) {
                android.widget.Toast.makeText(requireContext(),
                        "图片已保存，但当前桌面不支持自动添加图标",
                        android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            boolean pinned = CustomIconManager.pinShortcut(requireContext());
            android.widget.Toast.makeText(requireContext(),
                    pinned ? "图片已保存，请在桌面弹窗中确认添加"
                            : "图片已保存，但添加桌面图标未成功",
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /** 应用图标选择：8 种配色 + 自定义图片（以桌面快捷方式承载） */
    private void showIconPicker() {
        final boolean hasCustom = CustomIconManager.hasCustom(requireContext());
        java.util.List<String> items = new java.util.ArrayList<>();
        for (String n : IconSwitcher.NAMES) items.add(n);
        items.add("自定义图片…");
        if (hasCustom) items.add("移除自定义图标");
        final String[] arr = items.toArray(new String[0]);

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("应用图标")
                .setItems(arr, (d, which) -> {
                    if (which < IconSwitcher.NAMES.length) {
                        settings.setIconVariant(which);
                        IconSwitcher.apply(requireContext(), which);
                        refreshValues();
                        android.widget.Toast.makeText(requireContext(),
                                "图标已切换，若桌面未更新请重启桌面",
                                android.widget.Toast.LENGTH_SHORT).show();
                    } else if (which == IconSwitcher.NAMES.length) {
                        pickIconImage();
                    } else {
                        CustomIconManager.clear(requireContext());
                        refreshValues();
                        android.widget.Toast.makeText(requireContext(),
                                "已移除自定义图标；桌面若仍有该图标请手动删除快捷方式",
                                android.widget.Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void pickIconImage() {
        android.content.Intent i = new android.content.Intent(
                android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_PICK_ICON);
        } catch (Throwable t) {
            android.widget.Toast.makeText(requireContext(),
                    "无法打开相册", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private static final int REQ_PICK_IMAGE = 201;

    /** 选全屏闹钟铃声 */
    private static final int REQ_PICK_ALARM_SOUND = 204;
    /** 选图后存进预设槽（区别于直接应用） */
    private static final int REQ_PICK_PRESET = 203;
    /** 正在选图的目标预设槽；-1 表示无 */
    private int pendingPreset = -1;
    private static final int REQ_PICK_ICON = 202;

    /** 立即把壁纸刷到主界面，无需重启 Activity */
    private void applyWallpaperNow() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).applyWallpaperNow();
        }
    }

    /** 特殊星期多选对话框 */
    private void showSpecialPicker() {
        java.util.Set<String> cur = settings.getSpecialDows();
        final boolean[] checked = new boolean[7];
        for (int i = 0; i < 7; i++) checked[i] = cur.contains(String.valueOf(i + 1));

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("特殊标记星期")
                .setMultiChoiceItems(DOW_NAMES, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(R.string.save, (d, w) -> {
                    java.util.Set<String> sel = new java.util.HashSet<>();
                    for (int i = 0; i < 7; i++) if (checked[i]) sel.add(String.valueOf(i + 1));
                    settings.setSpecialDows(sel);
                    // 特殊星期变了，前夜提醒要按新的日子重排
                    new AlarmScheduler(requireContext()).scheduleSpecialReminder();
                    // 同步落盘后立即回读校验，避免设置未生效却无提示
                    java.util.Set<String> saved = settings.getSpecialDows();
                    refreshValues();
                    android.widget.Toast.makeText(requireContext(),
                            "已设置：" + specialText(saved), android.widget.Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 删除用药：列出全部计划，选中后二次确认再删 */
    private void showDeletePicker() {
        java.util.List<Medication> meds = new MedStore(requireContext()).loadAll();
        if (meds.isEmpty()) {
            android.widget.Toast.makeText(requireContext(),
                    "还没有任何用药计划", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        // 按时间排序，便于查找
        java.util.Collections.sort(meds, (a, b) ->
                (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute));

        final String[] items = new String[meds.size()];
        for (int i = 0; i < meds.size(); i++) {
            Medication m = meds.get(i);
            String t = String.format(java.util.Locale.US, "%02d:%02d", m.hour, m.minute);
            String repeat = (m.repeatMode == 0) ? "每天" : m.weekdayString();
            items[i] = t + "  " + m.name
                    + (m.dosage != null && !m.dosage.isEmpty() ? " · " + m.dosage : "")
                    + "  （" + repeat + "）";
        }

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("选择要删除的用药")
                .setItems(items, (d, which) -> confirmDelete(meds.get(which)))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void confirmDelete(Medication m) {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("确认删除")
                .setMessage("将删除「" + m.name + "」，同时取消它所有待触发的提醒。此操作不可撤销。")
                .setPositiveButton("删除", (d, w) -> {
                    // 先撤销该药全部闹钟与通知，再删数据
                    AlarmScheduler scheduler = new AlarmScheduler(requireContext());
                    scheduler.cancel(m.id);
                    new Notifier(requireContext()).cancel(m.id);
                    new MedStore(requireContext()).delete(m.id);
                    scheduler.scheduleAll();
                    WidgetUpdater.updateAll(requireContext());
                    refreshValues();
                    android.widget.Toast.makeText(requireContext(),
                            "已删除「" + m.name + "」", android.widget.Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private int indexOf(int[] arr, int value) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == value) return i;
        return 1;
    }

    /** 更新日志里的版本条数，用于在设置页显示入口摘要 */
    private int countChangelogVersions() {
        java.io.InputStream is = null;
        try {
            is = requireContext().getAssets().open("changelog.json");
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return new org.json.JSONArray(bos.toString("UTF-8")).length();
        } catch (Exception e) {
            return 0;
        } finally {
            try { if (is != null) is.close(); } catch (Exception ignored) {}
        }
    }

    private interface OnPick { void onPick(int which); }

    private void showChoice(String title, String[] items, int checked, OnPick cb) {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setSingleChoiceItems(items, checked,
                        (dialog, which) -> {
                            cb.onPick(which);
                            dialog.dismiss();
                        })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
