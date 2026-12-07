package com.medreminder.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.BitmapShader;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;

/** 主界面：自定义底栏 + Fragment 切换 + 悬浮加号 */
public class MainActivity extends AppCompatActivity {

    private GlassFrameLayout glassRoot;
    private FrameLayout fragmentContainer;
    private View navBar;
    private View wallpaperScrim;
    private FrameLayout backdropLayer;
    private LiquidGlassNavView navGlass;
    private View[] navItems = new View[4];
    private ImageView[] navIcons = new ImageView[4];
    private android.widget.TextView[] navLabels = new android.widget.TextView[4];
    private int currentTab = 0;

    /**
     * 各标签页的 Fragment 实例缓存。
     * 之前每次切换都 new 一个再 replace —— 布局要重新 inflate、数据要重新读一遍，
     * 所以切页会顿一下。改成实例复用 + show/hide，切换只切可见性。
     */
    private final Fragment[] tabCache = new Fragment[4];

    private static final int[] NAV_IDS = {
            R.id.nav_today, R.id.nav_schedule, R.id.nav_history, R.id.nav_settings};
    private static final int[] NAV_ICON_IDS = {
            R.id.nav_today_icon, R.id.nav_schedule_icon,
            R.id.nav_history_icon, R.id.nav_settings_icon};
    private static final int[] NAV_LABEL_IDS = {
            R.id.nav_today_label, R.id.nav_schedule_label,
            R.id.nav_history_label, R.id.nav_settings_label};
    private static final String[] NAV_KEYS = {"today", "schedule", "history", "settings"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        applyThemeMode();

        // 壁纸模式：换用半透明卡片主题。
        // 必须在 super.onCreate 之前，否则布局已按旧主题解析，卡片不会变透明。
        if (new SettingsStore(this).isWallpaperMode()) {
            setTheme(R.style.Theme_Medication_Wallpaper);
        }

        super.onCreate(savedInstanceState);

        // 沉浸式：内容延伸到系统栏下
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        setContentView(R.layout.activity_main);

        // 界面被系统重建时，把已恢复的 Fragment 接回缓存，避免重复 new 造成叠层
        if (savedInstanceState != null) {
            for (Fragment fr : getSupportFragmentManager().getFragments()) {
                if (!fr.isAdded()) continue;
                if (fr instanceof TodayFragment) tabCache[0] = fr;
                else if (fr instanceof ScheduleFragment) tabCache[1] = fr;
                else if (fr instanceof HistoryFragment) tabCache[2] = fr;
                else if (fr instanceof StatsFragment) tabCache[2] = fr;
                else if (fr instanceof SettingsFragment) tabCache[3] = fr;
            }
        }

        // 打开 App 时就把通知渠道准备好：顺带清掉旧版遗留的重复渠道，
        // 不必等到下一次提醒发出才清理。
        try {
            new Notifier(this);
        } catch (Throwable ignored) {
        }

        glassRoot = findViewById(R.id.glass_root);
        backdropLayer = findViewById(R.id.backdrop_layer);
        fragmentContainer = findViewById(R.id.fragment_container);
        navBar = findViewById(R.id.bottom_nav);
        wallpaperScrim = findViewById(R.id.wallpaper_scrim);
        navGlass = findViewById(R.id.liquid_nav_glass);

        initNav();
        setupLiquidNavGlass();

        // 确保图标 alias 状态与设置一致
        IconSwitcher.apply(this, new SettingsStore(this).getIconVariant());

        applySystemBarIcons();
        applyTabVisibility();
        applyInsets();
        applyWallpaper();

        if (savedInstanceState == null) {
            select(getFirstVisibleTabIndex());
        }

        requestNotificationPermission();

        // 启动入场：窗口淡入 + 内容轻微上浮。
        // 桌面图标点开那一下的"放大展开"由系统桌面绘制，这里接管的是展开之后的内容。
        overridePendingTransition(R.anim.app_in, R.anim.app_out);
        if (savedInstanceState == null) {
            final View content = findViewById(android.R.id.content);
            content.setAlpha(0f);
            content.setTranslationY(dp(10));
            content.animate().alpha(1f).translationY(0f)
                    .setDuration(280)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .start();
        }
    }

    private void initNav() {
        for (int i = 0; i < NAV_IDS.length; i++) {
            navItems[i] = findViewById(NAV_IDS[i]);
            navIcons[i] = findViewById(NAV_ICON_IDS[i]);
            navLabels[i] = findViewById(NAV_LABEL_IDS[i]);
            // 点击与拖动统一交给玻璃层处理（它要同时接管指示器拖拽），
            // 所以不让每个标签自己成为触摸目标，否则事件会被抢走。
            navItems[i].setClickable(false);
        }
        if (navGlass != null) navGlass.setOnTabSelectedListener(this::onGlassTabSelected);
        applyThirdTab();
        applyNavShape();
    }

    /** 玻璃层回传的是「可见 tab 的下标」，这里换算成完整下标再切换 */
    private void onGlassTabSelected(int visibleIndex) {
        int n = 0;
        for (int i = 0; i < navItems.length; i++) {
            if (navItems[i] != null && navItems[i].getVisibility() == View.VISIBLE) {
                if (n == visibleIndex) {
                    select(i);
                    return;
                }
                n++;
            }
        }
    }

    /**
     * 指示器形状：参照实现只有 CircleShape（全圆），半径 = 短边一半。
     * 这里不再用设置项干预 —— 之前「方」模式给的 16dp 圆角正是
     * 「看起来小气」的原因之一。
     */
    private void applyNavShape() {
        // no-op：形状由 LiquidGlassNavView.layoutIndicator() 统一决定
    }

    /** 把「可见 tab 数 + 当前选中位」同步给玻璃层，驱动指示器位置 */
    private void syncGlassIndicator() {
        if (navGlass == null) return;
        int visible = 0, visibleSel = 0;
        for (int i = 0; i < navItems.length; i++) {
            if (navItems[i] != null && navItems[i].getVisibility() == View.VISIBLE) {
                if (i == currentTab) visibleSel = visible;
                visible++;
            }
        }
        navGlass.setTabState(Math.max(1, visible), visibleSel);
    }

    /**
     * 配置液态玻璃胶囊。
     *
     * 着色器移植自 HyperIsland（MIT）中的纯 AGSL 部分，这里用 RuntimeShader +
     * BitmapShader 在 View 体系落地：折射 + 色散 + 边缘高光/对侧阴影。
     * 采样位图在外部一次性生成，因此没有每帧重采样整屏的开销。
     */
    private void setupLiquidNavGlass() {
        if (navGlass == null) return;

        float d = getResources().getDisplayMetrics().density;
        navGlass.setCornerRadiusPx(32 * d);       // 64dp 高 → 全圆胶囊
        // 纯透明底栏：容器**不画任何背景**，下层内容直接透出来。
        // 之前为了「玻璃折射」每帧抓取整层内容做采样位图 —— 那套做法既做不出
        // 真玻璃（位移折射会撕碎文字），又导致滚动时 UI 线程疯狂分配位图、
        // 首页列表滑不动。现在彻底移除采样，纯透明 + 淡色指示器 + 细描边。
        navGlass.setContainerColor(ContextCompat.getColor(this, R.color.nav_container));
        navGlass.setIndicatorColor(ContextCompat.getColor(this, R.color.nav_indicator));
        navGlass.setIndicatorInsetPx(0f);
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void select(int idx) {
        boolean changed = (idx != currentTab);
        currentTab = idx;
        // 参照实现：选中项的图标与文字用强调色，未选中用 onSurface。
        // 选中指示器（那块淡色底）由玻璃层绘制，不在这里设背景。
        int selColor = ContextCompat.getColor(this, R.color.primary);
        int unselColor = ContextCompat.getColor(this, R.color.text_primary);
        for (int i = 0; i < navItems.length; i++) {
            boolean sel = (i == idx);
            navIcons[i].setColorFilter(sel ? selColor : unselColor);
            navLabels[i].setTextColor(sel ? selColor : unselColor);
        }
        // 仅在切换时给选中项一个轻微回弹；重复选中不触发
        if (changed && idx >= 0 && idx < navItems.length && navItems[idx] != null) {
            View box = navItems[idx];
            box.setScaleX(0.92f);
            box.setScaleY(0.92f);
            box.animate().scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .start();
        }
        syncGlassIndicator();
        Fragment f = fragmentFor(idx);
        if (f != null) {
            androidx.fragment.app.FragmentTransaction tx =
                    getSupportFragmentManager().beginTransaction();
            // 其余页面只隐藏、不销毁；并降到 STARTED，切回时 onResume 会重新触发数据刷新
            for (Fragment t : tabCache) {
                if (t != null && t != f && t.isAdded()) {
                    tx.hide(t);
                    tx.setMaxLifecycle(t, androidx.lifecycle.Lifecycle.State.STARTED);
                }
            }
            if (!f.isAdded()) {
                tx.add(R.id.fragment_container, f);
            } else {
                tx.show(f);
            }
            tx.setMaxLifecycle(f, androidx.lifecycle.Lifecycle.State.RESUMED);
            tx.commit();
        }
    }

    private Fragment fragmentFor(int idx) {
        // 第 3 个标签页由设置决定是历史还是统计；类型变了就重建缓存
        if (idx == 2) {
            boolean stats = new SettingsStore(this).getThirdTab() == 1;
            Fragment cached = tabCache[2];
            boolean match = stats ? (cached instanceof StatsFragment)
                    : (cached instanceof HistoryFragment);
            if (!match) {
                tabCache[2] = stats ? new StatsFragment() : new HistoryFragment();
            }
            return tabCache[2];
        }
        if (tabCache[idx] == null) {
            switch (idx) {
                case 0: tabCache[idx] = new TodayFragment(); break;
                case 1: tabCache[idx] = new ScheduleFragment(); break;
                case 3: tabCache[idx] = new SettingsFragment(); break;
            }
        }
        return tabCache[idx];
    }

    /** 第 3 个标签页的图标与文字随设置切换（历史 / 统计） */
    private void applyThirdTab() {
        boolean stats = new SettingsStore(this).getThirdTab() == 1;
        if (navIcons[2] != null) {
            navIcons[2].setImageResource(stats ? R.drawable.ic_tab_stats : R.drawable.ic_tab_history);
        }
        if (navLabels[2] != null) {
            navLabels[2].setText(stats ? "统计" : "历史");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyTabVisibility();
        applyNavShape();
        applyWallpaper();
        // 当前 Tab 被隐藏时，切到第一个可见 Tab；否则刷新选中配色
        if (!new SettingsStore(this).isTabVisible(NAV_KEYS[currentTab])) {
            select(getFirstVisibleTabIndex());
        } else {
            select(currentTab);
        }
    }

    /** 应用用户自选壁纸；未设置时恢复默认背景色 */
    private void applyWallpaper() {
        if (glassRoot == null || backdropLayer == null) return;
        boolean wpMode = new SettingsStore(this).isWallpaperMode();
        glassRoot.setBackgroundResource(R.drawable.bg_app);
        if (WallpaperManager.hasCustom(this)) {
            // 壁纸挂在背景层上（清晰壁纸，不做任何模糊）
            WallpaperManager.applyTo(backdropLayer);
            if (wallpaperScrim != null) {
                wallpaperScrim.setVisibility(View.VISIBLE);
                // 壁纸模式几乎不遮挡，让壁纸清晰可见；普通模式保留纱罩保证文字可读
                wallpaperScrim.setAlpha(wpMode ? 0.12f : 1f);
            }
        } else {
            backdropLayer.setBackground(null);
            if (wallpaperScrim != null) wallpaperScrim.setVisibility(View.GONE);
        }
    }

    private void applyThemeMode() {
        SettingsStore s = new SettingsStore(this);
        int mode = s.getThemeMode();
        int nightMode;
        if (mode == 1) nightMode = AppCompatDelegate.MODE_NIGHT_NO;
        else if (mode == 2) nightMode = AppCompatDelegate.MODE_NIGHT_YES;
        else nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        AppCompatDelegate.setDefaultNightMode(nightMode);
    }

    private void applySystemBarIcons() {
        boolean night = isNightMode();
        WindowInsetsControllerCompat c =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.setAppearanceLightStatusBars(!night);
        c.setAppearanceLightNavigationBars(!night);
    }

    private boolean isNightMode() {
        int m = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return m == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyInsets() {
        float d = getResources().getDisplayMetrics().density;
        ViewCompat.setOnApplyWindowInsetsListener(glassRoot, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            // 内容顶部让开状态栏
            fragmentContainer.setPadding(0, bars.top, 0, 0);
            // 底栏浮在系统导航栏之上。参照实现的底部留白是 12dp + 导航条高度。
            // 底栏内容是嵌在玻璃容器里的，所以只改容器的外边距即可。
            if (navGlass != null) {
                ViewGroup.MarginLayoutParams gp =
                        (ViewGroup.MarginLayoutParams) navGlass.getLayoutParams();
                gp.bottomMargin = (int) (d * 12) + bars.bottom;
                navGlass.setLayoutParams(gp);
            }
            return insets;
        });
    }

    private void applyTabVisibility() {
        SettingsStore s = new SettingsStore(this);
        boolean anyVisible = false;
        for (int i = 0; i < navItems.length; i++) {
            boolean vis = s.isTabVisible(NAV_KEYS[i]);
            navItems[i].setVisibility(vis ? View.VISIBLE : View.GONE);
            anyVisible |= vis;
        }
        // 全部 Tab 隐藏时把整个玻璃容器一起收起，避免留下空胶囊
        if (navGlass != null) navGlass.setVisibility(anyVisible ? View.VISIBLE : View.GONE);
    }

    /** 供设置页在改动后立即刷新底栏（Tab 可见性 + 选中底色形状） */
    public void refreshNavFromSettings() {
        applyTabVisibility();
        applyNavShape();
        select(currentTab);
    }

    /** 供设置页在更换壁纸后立即生效，无需重启 */
    public void applyWallpaperNow() {
        applyWallpaper();
    }

    private int getFirstVisibleTabIndex() {
        SettingsStore s = new SettingsStore(this);
        for (int i = 0; i < NAV_KEYS.length; i++) {
            if (s.isTabVisible(NAV_KEYS[i])) return i;
        }
        return 0;
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
            }
        }
    }
}
