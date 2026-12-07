package com.medreminder.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

/**
 * 液态玻璃容器（亚克力效果）。
 * 通过半透明染色 + 顶部高光渐变 + 描边，模拟磨砂玻璃质感。
 * 样式：
 *   0 = 无背景（透明）
 *   1 = 纯色
 *   2 = 玻璃（浅色亚克力）
 *   3 = 玻璃（深色亚克力）
 * 全版本可用，无 API 依赖。
 */
public class GlassFrameLayout extends FrameLayout {

    private final RectF dstRect = new RectF();
    private final Path clipPath = new Path();
    private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float density = 1f;
    private int navStyle = 3;
    private View navView;

    public GlassFrameLayout(Context c) { super(c); init(); }
    public GlassFrameLayout(Context c, AttributeSet a) { super(c, a); init(); }
    public GlassFrameLayout(Context c, AttributeSet a, int d) { super(c, a, d); init(); }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        strokePaint.setStyle(Paint.Style.STROKE);
        setWillNotDraw(false);
    }

    public void setNavStyle(int style) {
        this.navStyle = style;
        invalidate();
    }

    public void setNavView(View v) {
        this.navView = v;
    }

    private boolean wantsAnyGlass() {
        // 已停用玻璃自绘，改用 drawable 背景（bg_nav_glass）
        return false;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (wantsAnyGlass() && navView != null && navView.getWidth() > 0) {
            float pad = density * 8;
            dstRect.set(navView.getLeft() - pad, navView.getTop() - pad,
                    navView.getRight() + pad, navView.getBottom() + pad);
            float radius = density * 28;

            boolean isDark = isDarkTheme();
            // 样式 3 强制用深色玻璃（亚克力深灰），样式 2 跟随主题
            boolean glassDark = (navStyle == 3) ? true : isDark;

            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(dstRect, radius, radius, Path.Direction.CW);
            canvas.clipPath(clipPath);

            // 1) 染色层
            tintPaint.setColor(glassDark ? 0xD8202430 : 0xC8FFFFFF);
            canvas.drawRoundRect(dstRect, radius, radius, tintPaint);

            // 2) 顶部高光渐变（模拟玻璃反光）
            android.graphics.LinearGradient lg = new android.graphics.LinearGradient(
                    dstRect.left, dstRect.top, dstRect.left, dstRect.bottom,
                    glassDark ? new int[]{0x2EFFFFFF, 0x00FFFFFF} : new int[]{0x5AFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.6f},
                    Shader.TileMode.CLAMP);
            Paint hl = new Paint(Paint.ANTI_ALIAS_FLAG);
            hl.setShader(lg);
            canvas.drawRoundRect(dstRect, radius, radius, hl);

            // 3) 描边（玻璃边缘光）
            strokePaint.setStrokeWidth(density * 0.8f);
            strokePaint.setColor(glassDark ? 0x2EFFFFFF : 0x66FFFFFF);
            canvas.drawRoundRect(dstRect, radius, radius, strokePaint);

            canvas.restore();
        }
        super.dispatchDraw(canvas);
    }

    private boolean isDarkTheme() {
        int mode = getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }
}
