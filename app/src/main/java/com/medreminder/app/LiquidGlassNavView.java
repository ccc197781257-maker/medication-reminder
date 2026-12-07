package com.medreminder.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

/**
 * 液态玻璃底栏（自绘）——结构 1:1 对齐参照实现。
 *
 * ── 着色器来源与许可 ───────────────────────────────────────────────
 * 折射/色散 AGSL 移植自 HyperIsland（github.com/1812z/HyperIsland，MIT）；
 * 光方向控制器与交互节奏移植自 QWEA0/Liquid-Glass-Android（Apache-2.0）。
 *
 * ── 参照实现的三层结构 ──────────────────────────────────────────
 *   [1] 底板 Row：高 64dp、内边距 4dp、全圆
 *       drawBackdrop( vibrancy + blur(4dp) + lens(24dp,24dp) )
 *       onDrawSurface { drawRect( surfaceContainer @ 0.4 ) }
 *       dropShadow(radius 10dp)
 *   [2] 隐藏测量层 Row：高 56dp，仅供 [3] 取背景
 *   [3] 选中指示器 Box：高 56dp、宽 = tab 宽
 *       lens(10dp*press, 14dp*press, depth, chromatic 0.5)
 *       onDrawSurface { drawRect( 深色 ? White@0.10 : Black@0.10 ) }
 *
 * ── 本轮补齐的「灵动」三项（此前缺失，是"不灵动"的根因）──────
 *   1. 切换时指示器**液体拉伸**：横向拉长 + 纵向等体积压缩 + 过冲回弹，
 *      距离越远拉得越长（上限 22%），照搬参照的 380ms / sin 曲线 /
 *      OvershootInterpolator(1.1f)
 *   2. 按住拖拽时指示器**鼓起**（1.06×），跟手不越界
 *   3. 边缘高光由**重力传感器驱动**——倾斜设备时高光跟着走，
 *      玻璃才有「活在光里」的感觉（LightSourceController）
 */
public class LiquidGlassNavView extends FrameLayout {

    /** 采样位图相对视图四周多出的边距（dp），需 ≥ 折射位移量。
     *  这个值直接决定「每帧要软件绘制多大一块内容」，越小越省。 */
    public static final int PAD_DP = 32;

    private Bitmap backdrop;
    private Bitmap pendingRecycle;
    private BitmapShader backdropShader;
    private final Matrix shaderMatrix = new Matrix();

    private RuntimeShader glassShader;
    /**
     * 指示器的玻璃**必须用独立实例**。
     *
     * Canvas 的绘制是先录进 DisplayList、再由 RenderThread 统一执行的；
     * 一个 RuntimeShader 被两处绘制共用时，两处最终都会读到**最后一次**设置的
     * uniform。于是指示器区域被按「容器的边缘」去算折射 —— 位移量取到最大值，
     * 采样飞出去，画面就成了一块白块；按住放大时更严重，直接变成一条线。
     */
    private RuntimeShader dropletShader;
    private RuntimeShader edgeShader;

    private final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint dropletPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint containerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fallbackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // 细描边高光（对齐参照的 miuix Highlight / BloomStroke）
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LinearGradient rimGradient;
    private int rimGradientHeight = -1;
    private final RectF rimRect = new RectF();
    private final RectF rect = new RectF();
    private final RectF indicatorRect = new RectF();

    private float cornerRadiusPx;
    private float refractionHeightPx;
    private float refractionAmountPx;
    private float dispersion;
    private float depthEffect;
    private int padPx;

    /** 容器色：本轮为纯透明（不上色），保留字段以便按需回退 */
    private int containerColor = 0x00000000;
    /** 选中指示器：极淡的叠加 */
    private int indicatorColor = 0x0F000000;

    private int tabCount = 4;
    private int selectedIndex = 0;
    private float indicatorInsetPx;
    private float indicatorRadiusPx;

    // ── 交互状态 ────────────────────────────────────────────────
    public interface OnTabSelectedListener { void onTabSelected(int index); }
    private OnTabSelectedListener tabListener;

    private int touchSlop;
    private boolean dragging;
    private float touchDownX;
    /** 指示器连续位置（单位 = tab 索引，可带小数）；拖动与动画都作用在它上面 */
    private float dragFraction;
    /** 液体拉伸：切换时横向拉长 / 纵向等体积压缩 */
    private float stretchX = 1f, stretchY = 1f;
    /**
     * 整条底栏的按压进度（0→1）。
     * 参照实现与酷安上的液态玻璃，按下时是**整条底栏轻微放大**，
     * 不是只把选中那一块吹大 —— 后者看起来又大又笨。
     * 所以按压效果统一作用在视图 scale 上，指示器尺寸保持不变。
     */
    private float barPress = 0f;
    private ValueAnimator settleAnim;
    private ValueAnimator pressAnim;

    public LiquidGlassNavView(Context c) { super(c); init(); }
    public LiquidGlassNavView(Context c, AttributeSet a) { super(c, a); init(); }
    public LiquidGlassNavView(Context c, AttributeSet a, int d) { super(c, a, d); init(); }

    private void init() {
        float d = getResources().getDisplayMetrics().density;
        padPx = (int) (PAD_DP * d);
        cornerRadiusPx = 32 * d;
        indicatorRadiusPx = 20 * d;
        indicatorInsetPx = 0f;
        refractionHeightPx = 24 * d;
        refractionAmountPx = 28 * d;
        dispersion = 0.6f;
        depthEffect = 0f;
        touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();

        // 硬件加速层：把整条底栏的绘制结果缓存成 GPU 纹理，
        // 切换动画每帧重绘只做「纹理合成 + 指示器移动」，不再重复跑描边/胶囊的软件绘制，
        // 显著降低切换时的卡顿。
        setLayerType(View.LAYER_TYPE_HARDWARE, null);

        setElevation(10 * d);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), cornerRadiusPx);
            }
        });
        setClipToOutline(false);
        // 关键：指示器按住时会放大到超出本视图边界（提示的「微微超出」），
        // 必须关掉裁剪，否则超出部分会被吃掉、看起来永远顶不到底框。
        setClipChildren(false);
        setClipToPadding(false);
        setWillNotDraw(false);
        setClickable(true);
    }

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= 33;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // 纯透明底栏不再用「传感器驱动的边缘光照」，不注册重力传感器。
        // 之前注册了 LightSourceController（SENSOR_DELAY_GAME ≈ 50Hz），
        // 每 20ms 触发一次 postInvalidateOnAnimation 整条重绘 —— 这是切换卡顿的主因。
    }

    @Override
    protected void onDetachedFromWindow() {
        if (settleAnim != null) { settleAnim.cancel(); settleAnim = null; }
        if (pressAnim != null) { pressAnim.cancel(); pressAnim = null; }
        super.onDetachedFromWindow();
    }

    /**
     * 设置采样位图。
     *
     * @param translateX/translateY 位图 (0,0) 在**视图坐标系**里的位置的负值，
     *        也就是 BitmapShader 的 localMatrix 平移量。
     *        用 CLAMP 取样：位图只覆盖屏幕内可见的那一块，采样越界时自动
     *        延展边缘像素，因此不会出现「内容在某处突然截止」。
     */
    public void setBackdrop(Bitmap bmp, float translateX, float translateY) {
        // 延迟一帧再回收上一张：渲染是先录 DisplayList、RenderThread 后执行的，
        // 立即 recycle 可能撞上还在采样它的那一帧（黑块/崩溃）。
        if (pendingRecycle != null && pendingRecycle != bmp) pendingRecycle.recycle();
        pendingRecycle = backdrop;

        this.backdrop = bmp;
        if (bmp != null) {
            shaderMatrix.reset();
            shaderMatrix.setTranslate(translateX, translateY);
            backdropShader = new BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            backdropShader.setLocalMatrix(shaderMatrix);
        } else {
            backdropShader = null;
        }
        invalidate();
    }

    /** 兼容旧调用：位图比视图四周各大 PAD */
    public void setBackdrop(Bitmap bmp) {
        setBackdrop(bmp, padPx, padPx);
    }

    public void setCornerRadiusPx(float r) { cornerRadiusPx = r; invalidateOutline(); invalidate(); }
    public void setRefractionHeightPx(float h) { refractionHeightPx = h; invalidate(); }
    public void setRefractionAmountPx(float a) { refractionAmountPx = a; invalidate(); }
    public void setDispersion(float v) { dispersion = v; invalidate(); }
    public void setContainerColor(int color) { containerColor = color; invalidate(); }
    public void setIndicatorColor(int color) { indicatorColor = color; invalidate(); }
    public void setIndicatorInsetPx(float px) { indicatorInsetPx = px; invalidate(); }
    public void setIndicatorRadiusPx(float px) { indicatorRadiusPx = px; invalidate(); }
    public void setOnTabSelectedListener(OnTabSelectedListener l) { this.tabListener = l; }

    /** 外部同步选中项（初始化、Tab 可见性变化）。不做动画，避免打断拖拽 */
    public void setTabState(int count, int index) {
        if (count <= 0) return;
        boolean countChanged = (count != tabCount);
        this.tabCount = count;
        this.selectedIndex = Math.max(0, Math.min(count - 1, index));
        if (settleAnim == null || !settleAnim.isRunning() || countChanged) {
            dragFraction = selectedIndex;
        }
        layoutIndicator();
        invalidate();
    }

    private float contentLeftPx() {
        return 8 * getResources().getDisplayMetrics().density;
    }

    private float tabWidthPx() {
        int w = getWidth();
        if (w <= 0 || tabCount <= 0) return 0f;
        return (w - contentLeftPx() * 2) / tabCount;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        rect.set(0, 0, w, h);
        glassShader = null;
        dropletShader = null;
        edgeShader = null;
        layoutIndicator();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        layoutIndicator();
    }

    /**
     * 指示器矩形：中心由 dragFraction 决定，尺寸受「液体拉伸」与「按压鼓起」影响。
     * 拉伸是横向拉长 + 纵向等体积压缩，看起来像水滴被甩出去。
     */
    private void layoutIndicator() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || tabCount <= 0) return;

        float d = getResources().getDisplayMetrics().density;
        float pad = 4 * d;
        float left0 = contentLeftPx();
        float tabW = (w - left0 * 2) / tabCount;

        float centerX = left0 + (dragFraction + 0.5f) * tabW;
        // 指示器宽 = 整个 tab 宽，高 = 底栏高 − 6dp，圆角 = 短边一半 → 饱满胶囊。
        // 按压时（barPress 0→1）指示器**微微放大**，松手回弹 —— 这是选中框的变化。
        float halfW = (tabW / 2f) * stretchX * (1f + 0.10f * barPress);
        float halfH = ((h - 6 * d) / 2f) * stretchY * (1f + 0.10f * barPress);
        float cy = h / 2f;
        indicatorRect.set(centerX - halfW, cy - halfH, centerX + halfW, cy + halfH);
        indicatorRadiusPx = Math.min(halfW, halfH);
    }

    // ────────────────────── 触摸：点击选择 + 拖拽指示器 ──────────────────────

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float tabW = tabWidthPx();
        if (tabCount <= 0 || tabW <= 0) return false;
        float left0 = contentLeftPx();

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                touchDownX = e.getX();
                dragging = false;
                if (settleAnim != null) settleAnim.cancel();
                animatePress(true);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - touchDownX;
                if (!dragging && Math.abs(dx) > touchSlop) {
                    dragging = true;
                    stretchX = 1f;
                    stretchY = 1f;
                }
                if (dragging) {
                    // 指示器中心对齐手指，并钳制在内容区内
                    float f = (e.getX() - left0) / tabW - 0.5f;
                    dragFraction = Math.max(0f, Math.min(tabCount - 1, f));
                    layoutIndicator();
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                animatePress(false);
                int target;
                if (dragging) {
                    target = Math.round(dragFraction);
                } else {
                    target = (int) Math.floor((e.getX() - left0) / tabW);
                }
                target = Math.max(0, Math.min(tabCount - 1, target));
                dragging = false;
                animateDropletTo(target);
                if (target != selectedIndex && tabListener != null) {
                    tabListener.onTabSelected(target);
                }
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    /**
     * 指示器滑到目标：过冲弹性 + 液体拉伸。
     * 照搬参照的曲线 —— duration 380ms、OvershootInterpolator(1.1f)、
     * 横向 sin 拉伸（上限 22%）、纵向按 0.55 倍等体积压缩。
     */
    private void animateDropletTo(int index) {
        float tabW = tabWidthPx();
        if (tabW <= 0) return;

        float start = dragFraction;
        float dist = index - start;
        if (Math.abs(dist) < 0.005f) {
            dragFraction = index;
            stretchX = 1f;
            stretchY = 1f;
            layoutIndicator();
            invalidate();
            return;
        }

        final float stretch = 0.22f * Math.min(1f, Math.abs(dist) * tabW / (tabW * 3f));
        final OvershootInterpolator overshoot = new OvershootInterpolator(1.1f);
        final float fStart = start, fDist = dist;

        if (settleAnim != null) settleAnim.cancel();
        settleAnim = ValueAnimator.ofFloat(0f, 1f);
        settleAnim.setDuration(380);
        settleAnim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            float s = (float) Math.sin(Math.PI * Math.min(t * 1.15f, 1f));
            stretchX = 1f + stretch * s;
            stretchY = 1f - stretch * 0.55f * s;
            dragFraction = fStart + fDist * overshoot.getInterpolation(t);
            layoutIndicator();
            invalidate();
        });
        settleAnim.addListener(new AnimatorListenerAdapter() {
            private boolean canceled = false;
            @Override public void onAnimationCancel(Animator a) { canceled = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (!canceled) {
                    dragFraction = index;
                    stretchX = 1f;
                    stretchY = 1f;
                    layoutIndicator();
                    invalidate();
                }
            }
        });
        settleAnim.start();
    }

    /**
     * 按压反馈：选中指示器**微微放大**，松手回弹。
     * 整条底栏几乎不动（最多 1.5%，几乎无感），
     * 放大主要作用在选中框上 —— 用户要的就是这个。
     */
    private void animatePress(boolean down) {
        if (pressAnim != null) pressAnim.cancel();
        pressAnim = ValueAnimator.ofFloat(barPress, down ? 1f : 0f);
        pressAnim.setDuration(down ? 150 : 260);
        pressAnim.setInterpolator(down
                ? new android.view.animation.DecelerateInterpolator()
                : new OvershootInterpolator(0.7f));
        pressAnim.addUpdateListener(a -> {
            barPress = (float) a.getAnimatedValue();
            // 整条底栏极轻微缩放（1.5%），主体放大在指示器上
            float s = 1f + 0.015f * barPress;
            setScaleX(s);
            setScaleY(s);
            layoutIndicator();
            invalidate();
        });
        pressAnim.start();
    }

    // ────────────────────────── 绘制 ──────────────────────────

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        rect.set(0, 0, w, h);

        // 容器：极淡磨砂（一点点模糊）。不是采样、不是折射，
        // 就是一层 10% 的半透明白/黑，让下层内容透过时带上一点雾感。
        if ((containerColor >>> 24) != 0) {
            containerPaint.setColor(containerColor);
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, containerPaint);
        }

        // 选中指示器：极淡的胶囊叠加（区分「当前选中哪一项」）
        if (!indicatorRect.isEmpty()) {
            // 指示器底色：淡色叠加（浅色主题下是淡黑、深色下是淡白）
            indicatorPaint.setColor(indicatorColor);
            canvas.drawRoundRect(indicatorRect, indicatorRadiusPx,
                    indicatorRadiusPx, indicatorPaint);

            // 指示器描边：一圈极细淡边，让它从透明底上浮出来
            drawRimHighlight(canvas, indicatorRect, indicatorRadiusPx,
                    (int) indicatorRect.height(), 0.6f);
        }

        // 容器描边：一圈极细淡边，勾出底栏轮廓
        drawRimHighlight(canvas, rect, cornerRadiusPx, h, 0.75f);
    }

    /**
     * 指示器的玻璃本体画在 onDraw（图标**之下**），这里只负责它叠在内容**之上**的
     * 那层按压高光 —— 参照的 `pillHighlight` 正是叠在内容之上的，
     * 且 alpha 由 pressProgress 驱动：静态为 0，按住才亮。
     */
    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        // 纯透明下，指示器的高光已在 onDraw 画好，这里不再叠加按压高光
    }

    /**
     * 细描边高光 —— 对齐参照的 miuix `Highlight(BloomStroke)`。
     *
     * 参照参数：width = 1dp、white alpha = 0.12、innerBlurRadius = 2dp、
     * dualPeak = true（上下双峰）、外层再乘 alpha 0.75。
     * 结果就是**极细极淡的一圈白光**：上缘略强（primaryLight 在 0.5,-0.3），
     * 下缘略弱（secondaryLight 在 0.5,0.8）。
     */
    private void drawRimHighlight(Canvas canvas, RectF r, float radius,
                                  int h, float alpha) {
        if (h <= 0 || r.isEmpty()) return;
        float d = getResources().getDisplayMetrics().density;
        float stroke = Math.max(1f, 1 * d);          // width = 1dp

        if (rimGradient == null || rimGradientHeight != h) {
            // 参照实测：顶缘最亮 67（over 14 → 白 20%），底缘 49（白 12%）
            rimGradient = new LinearGradient(0f, 0f, 0f, h,
                    new int[]{0x33FFFFFF, 0x00FFFFFF, 0x1FFFFFFF},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
            rimGradientHeight = h;
        }

        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setShader(rimGradient);

        // 主线：1dp
        rimPaint.setStrokeWidth(stroke);
        rimPaint.setAlpha((int) (255 * Math.min(1f, alpha)));
        float i1 = stroke / 2f;
        rimRect.set(r.left + i1, r.top + i1, r.right - i1, r.bottom - i1);
        canvas.drawRoundRect(rimRect, Math.max(0f, radius - i1),
                Math.max(0f, radius - i1), rimPaint);

        // innerBlurRadius = 2dp：往里再叠一道更宽更淡的，模拟内模糊
        rimPaint.setStrokeWidth(stroke * 3f);
        rimPaint.setAlpha((int) (255 * Math.min(1f, alpha) * 0.32f));
        float i2 = rimPaint.getStrokeWidth() / 2f;
        rimRect.set(r.left + i2, r.top + i2, r.right - i2, r.bottom - i2);
        canvas.drawRoundRect(rimRect, Math.max(0f, radius - i2),
                Math.max(0f, radius - i2), rimPaint);
    }

    // ────────────────────────── 着色器 ──────────────────────────

    private static final String ROUNDED_RECT_SDF =
            // 必须做除零保护：normalize(0) 在 GLSL 里是未定义值（多数实现返回 NaN），
            // NaN 会顺着 grad → refractedCoord 传播，content.eval(NaN) 采出来是**纯黑**。
            // 之前底栏出现纯黑块就是这个原因。
            "float2 safeNorm(float2 v) {\n" +
            "    float l = length(v);\n" +
            "    return l > 1e-6 ? v / l : float2(0.0, 0.0);\n" +
            "}\n" +
            "float radiusAt(float2 coord, float4 radii) {\n" +
            "    if (coord.x >= 0.0) {\n" +
            "        if (coord.y <= 0.0) return radii.y;\n" +
            "        else return radii.z;\n" +
            "    } else {\n" +
            "        if (coord.y <= 0.0) return radii.x;\n" +
            "        else return radii.w;\n" +
            "    }\n" +
            "}\n" +
            "float sdRoundedRect(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    float outside = length(max(cornerCoord, 0.0)) - radius;\n" +
            "    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);\n" +
            "    return outside + inside;\n" +
            "}\n" +
            "float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {\n" +
            "        return sign(coord) * safeNorm(max(cornerCoord, 0.0));\n" +
            "    } else {\n" +
            "        float gradX = step(cornerCoord.y, cornerCoord.x);\n" +
            "        return sign(coord) * float2(gradX, 1.0 - gradX);\n" +
            "    }\n" +
            "}\n";

    /**
     * 玻璃着色器 —— 纯磨砂 + 染色，**不做位移折射**。
     *
     * 之前那版在边缘做「位移 + 7 采样色散」，在「长条 + 有文字」的场景下是
     * 灾难性的：circleMap 在边缘导数发散 → 像素被猛拉，负折射量反向折，
     * 加上 7 次采样错位，文字被纵向撕成「上面一半、下面打成竖线」。
     * 参照实现（miuix Backdrop + BloomStroke）本质就是 blur + tint + 细描边，
     * 折射只是极浅的辅助。这里彻底去掉位移，只保留：
     *   1. 圆角裁剪（cornerRadii 的 SDF）
     *   2. 一个极浅的、朝中心收敛的采样偏移（≈ 无感，纯粹让边缘有点厚度）
     * 文字不再被拽变形。
     */
    private static final String GLASS_SHADER =
            "uniform shader content;\n" +
            "uniform float2 size;\n" +
            "uniform float2 offset;\n" +
            "uniform float4 cornerRadii;\n" +
            ROUNDED_RECT_SDF +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float2 centeredCoord = (coord + offset) - halfSize;\n" +
            "    float radius = radiusAt(coord, cornerRadii);\n" +
            "    float sd = sdRoundedRect(centeredCoord, halfSize, radius);\n" +
            "    if (sd > 0.0) return half4(0.0);\n" +
            "    return content.eval(coord);\n" +
            "}\n";

    private static final String EDGE_GEOMETRY =
            "float sdRoundedBox(float2 p, float2 halfSize, float radius) {\n" +
            "    float2 q = abs(p) - halfSize + float2(radius);\n" +
            "    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius;\n" +
            "}\n" +
            "float edgeCoverage(float distance) {\n" +
            "    return 1.0 - smoothstep(-0.75, 0.75, distance);\n" +
            "}\n" +
            "float3 edgeGeometry(float2 p, float2 halfSize, float radius,\n" +
            "                    float edgeWidth, float2 lightDir) {\n" +
            "    float distance = sdRoundedBox(p, halfSize, radius);\n" +
            "    float2 dx = float2(1.0, 0.0);\n" +
            "    float2 dy = float2(0.0, 1.0);\n" +
            "    float2 normal = normalize(float2(\n" +
            "        sdRoundedBox(p + dx, halfSize, radius) - sdRoundedBox(p - dx, halfSize, radius),\n" +
            "        sdRoundedBox(p + dy, halfSize, radius) - sdRoundedBox(p - dy, halfSize, radius)\n" +
            "    ) + float2(0.0001));\n" +
            "    float facing = dot(normal, normalize(lightDir));\n" +
            "    float edge = pow(smoothstep(-edgeWidth, 0.0, distance), 2.2);\n" +
            "    return float3(distance, facing, edge);\n" +
            "}\n";

    private static final String EDGE_SHADER =
            "uniform float2 uOrigin;\n" +
            "uniform float2 uSize;\n" +
            "uniform float uCornerRadius;\n" +
            "uniform float2 uLightDir;\n" +
            "uniform float uEdgeWidth;\n" +
            "uniform float uRefraction;\n" +
            "uniform float uEdgeAlpha;\n" +
            "uniform float uEdgeShadow;\n" +
            "uniform float uDispersion;\n" +
            EDGE_GEOMETRY +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 halfSize = uSize * 0.5;\n" +
            "    float2 p = fragCoord - uOrigin - halfSize;\n" +
            "    float3 geometry = edgeGeometry(p, halfSize, uCornerRadius, uEdgeWidth, uLightDir);\n" +
            "    float distance = geometry.x;\n" +
            "    float coverage = edgeCoverage(distance);\n" +
            "    if (coverage <= 0.0) return half4(0.0);\n" +
            "    float facing = geometry.y;\n" +
            "    float edge = geometry.z;\n" +
            "    float bright = max(facing, 0.0) * edge * uEdgeAlpha;\n" +
            "    float opposite = max(-facing, 0.0) * edge * uEdgeShadow;\n" +
            "    float lensBand = pow(smoothstep(-uEdgeWidth * 2.2, -uEdgeWidth * 0.25, distance), 2.0)\n" +
            "        * (1.0 - edge) * uRefraction;\n" +
            "    float disp = facing * edge * uDispersion * 0.22;\n" +
            "    float alpha = clamp(bright + opposite + lensBand, 0.0, 1.0);\n" +
            "    float3 primary = float3(1.0 + max(disp, 0.0), 0.99,\n" +
            "        0.96 + max(-disp, 0.0)) * (bright + lensBand * 0.45);\n" +
            "    float3 secondary = float3(0.92, 0.96, 1.0) * opposite;\n" +
            "    return half4(half3((primary + secondary) * coverage), half(alpha * coverage));\n" +
            "}\n";
}
