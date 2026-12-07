package com.medreminder.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 环形完成度进度。
 * 苹果「健身记录 / 健康」那种做法：一圈进度环 + 中心一个数字，
 * 比线性进度条更像一个「仪表」，也更省版面。
 */
public class RingProgressView extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private float progress;              // 0..1
    private String label = "";
    private int progColor = 0xFF007AFF;
    private int trackColor = 0xFFE5E5EA;
    private int textColor = 0xFF000000;
    private float strokePx;

    public RingProgressView(Context c) { super(c); init(); }
    public RingProgressView(Context c, AttributeSet a) { super(c, a); init(); }
    public RingProgressView(Context c, AttributeSet a, int s) { super(c, a, s); init(); }

    private void init() {
        float d = getResources().getDisplayMetrics().density;
        // 更细的环（5dp）+ 圆头，iOS 活动环的精致感
        strokePx = 5 * d;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(strokePx);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        progPaint.setStyle(Paint.Style.STROKE);
        progPaint.setStrokeWidth(strokePx);
        progPaint.setStrokeCap(Paint.Cap.ROUND);
        textPaint.setTextAlign(Paint.Align.CENTER);
        // 数字更大、加粗，作为视觉焦点
        textPaint.setTextSize(17 * d);
        textPaint.setFakeBoldText(true);
    }

    public void setProgress(float p) { progress = Math.max(0f, Math.min(1f, p)); invalidate(); }
    public void setLabel(String s) { label = (s == null) ? "" : s; invalidate(); }
    public void setProgressColor(int c) { progColor = c; invalidate(); }
    public void setTrackColor(int c) { trackColor = c; invalidate(); }
    public void setTextColor(int c) { textColor = c; invalidate(); }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - strokePx / 2f - 1f;

        trackPaint.setColor(trackColor);
        canvas.drawCircle(cx, cy, r, trackPaint);

        if (progress > 0f) {
            arcRect.set(cx - r, cy - r, cx + r, cy + r);
            progPaint.setColor(progColor);
            // 从 12 点方向起，顺时针
            canvas.drawArc(arcRect, -90f, 360f * progress, false, progPaint);
        }

        if (!label.isEmpty()) {
            textPaint.setColor(textColor);
            float ty = cy - (textPaint.descent() + textPaint.ascent()) / 2f;
            canvas.drawText(label, cx, ty, textPaint);
        }
    }
}
