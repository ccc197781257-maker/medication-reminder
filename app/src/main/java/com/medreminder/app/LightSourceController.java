package com.medreminder.app;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;
import android.view.View;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 传感器驱动的全局光源方向控制器。
 *
 * ── 为什么需要它 ────────────────────────────────────────────────
 * Apple Liquid Glass 的镜面高光**随设备姿态移动**：光源固定在「世界」里，
 * 玻璃一倾斜，高光就跟着走。静态光方向会让玻璃看起来像一张贴图，
 * 这是「不灵动」的主要来源之一。
 *
 * 移植自 QWEA0/Liquid-Glass-Android 的 LightSourceController（Apache-2.0）：
 *   重力向量 → 屏幕平面分量 = 「世界上方」在屏幕中的投影
 *   → 光线方向 = -上方向（view 坐标系 y 向下）
 *   → 低通滤波消抖；设备接近水平时按倾斜幅度渐变回默认方向
 *
 * 单例 + 引用计数：多个 View 共享一个传感器监听，全部 detach 后自动注销。
 */
public final class LightSourceController implements SensorEventListener {

    /** 默认光方向（无传感器 / 设备平放时）：左上射入 */
    private static final float DEFAULT_X = 0.866f;
    private static final float DEFAULT_Y = 0.5f;

    /** 低通滤波系数（SENSOR_DELAY_GAME ≈ 50Hz） */
    private static final float SMOOTHING = 0.14f;

    /** 变化阈值：超过才回调，避免静止时无意义重绘 */
    private static final float NOTIFY_EPSILON = 0.004f;

    private static final LightSourceController INSTANCE = new LightSourceController();

    public static LightSourceController get() { return INSTANCE; }

    private volatile float lightDirX = DEFAULT_X;
    private volatile float lightDirY = DEFAULT_Y;

    private final Set<View> listeners = new LinkedHashSet<>();
    private SensorManager sensorManager;
    private boolean registered;
    private float lastNotifiedX = DEFAULT_X;
    private float lastNotifiedY = DEFAULT_Y;

    private LightSourceController() {}

    public float getX() { return lightDirX; }
    public float getY() { return lightDirY; }

    /** 注册一个需要跟随光源重绘的视图（attach 时调用） */
    public void register(View view) {
        synchronized (listeners) {
            if (!listeners.add(view)) return;
            if (registered) return;
            Context ctx = view.getContext().getApplicationContext();
            SensorManager sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
            if (sm == null) return;
            Sensor sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
            if (sensor == null) sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (sensor == null) return;
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
            sensorManager = sm;
            registered = true;
        }
    }

    /** 注销视图（detach 时调用）；最后一个 View 注销后停用传感器 */
    public void unregister(View view) {
        synchronized (listeners) {
            listeners.remove(view);
            if (listeners.isEmpty() && registered && sensorManager != null) {
                sensorManager.unregisterListener(this);
                sensorManager = null;
                registered = false;
            }
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        float gx = event.values[0];
        float gy = event.values[1];

        int rotation = Surface.ROTATION_0;
        synchronized (listeners) {
            for (View v : listeners) {
                if (v.getDisplay() != null) {
                    rotation = v.getDisplay().getRotation();
                    break;
                }
            }
        }

        // 按屏幕方向重映射到当前朝向坐标
        float ux, uy;
        switch (rotation) {
            case Surface.ROTATION_90:  ux = -gy; uy = gx;  break;
            case Surface.ROTATION_180: ux = -gx; uy = -gy; break;
            case Surface.ROTATION_270: ux = gy;  uy = -gx; break;
            default:                   ux = gx;  uy = gy;  break;
        }

        // 屏幕平面内的重力分量大小 → 倾斜程度（0 = 平放，1 = 竖直）
        float planar = (float) Math.sqrt(ux * ux + uy * uy);
        float tilt = Math.min(1f, planar / SensorManager.GRAVITY_EARTH);

        float tx = DEFAULT_X, ty = DEFAULT_Y;
        if (planar > 0.5f) {
            float inv = 1f / planar;
            float sx = -ux * inv;
            float sy = uy * inv;
            // 平放时渐变回默认方向，避免方向抖动
            tx = sx * tilt + DEFAULT_X * (1f - tilt);
            ty = sy * tilt + DEFAULT_Y * (1f - tilt);
        }
        float len = (float) Math.sqrt(tx * tx + ty * ty);
        if (len > 1e-4f) { tx /= len; ty /= len; }

        // 低通滤波
        float nx = lightDirX + (tx - lightDirX) * SMOOTHING;
        float ny = lightDirY + (ty - lightDirY) * SMOOTHING;
        float nLen = (float) Math.sqrt(nx * nx + ny * ny);
        if (nLen > 1e-4f) { nx /= nLen; ny /= nLen; }
        lightDirX = nx;
        lightDirY = ny;

        if (Math.abs(nx - lastNotifiedX) > NOTIFY_EPSILON
                || Math.abs(ny - lastNotifiedY) > NOTIFY_EPSILON) {
            lastNotifiedX = nx;
            lastNotifiedY = ny;
            synchronized (listeners) {
                for (View v : listeners) v.postInvalidateOnAnimation();
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
