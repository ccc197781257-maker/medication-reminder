package com.medreminder.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 自定义应用图标。
 *
 * 【为什么不是直接改 APK 图标】
 * Android 的启动图标由 AndroidManifest 的 android:icon 在安装期固定，属于编译期资源；
 * activity-alias 也只能指向工程内预置的 drawable，无法在运行时替换成任意图片。
 * 因此这里采用系统提供的标准方案：把用户选的图片作为「桌面快捷方式」固定到桌面，
 * 该快捷方式的图标即为所选图片。这也是市面上各类「换图标」App 的通用做法。
 *
 * 快捷方式与 App 本体是两个独立入口，App 本体图标仍由「应用图标」里的配色方案控制。
 */
public class CustomIconManager {

    private static final String FILE_NAME = "custom_icon.png";
    private static final String SHORTCUT_ID = "medreminder_custom_icon";
    /** 图标边长，与各启动器自适应图标尺寸对齐 */
    private static final int ICON_SIZE = 432;

    private static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    public static boolean hasCustom(Context ctx) {
        File f = file(ctx);
        return f.exists() && f.length() > 0;
    }

    /** 从相册 Uri 导入：居中裁成正方形并保存为 PNG */
    public static boolean importFrom(Context ctx, Uri uri) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            // 先读尺寸做降采样，避免大图 OOM
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inJustDecodeBounds = true;
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return false;
            BitmapFactory.decodeStream(in, null, opt);
            in.close();
            in = null;

            int sample = 1;
            int maxSide = Math.max(opt.outWidth, opt.outHeight);
            while (maxSide / sample > ICON_SIZE * 2) sample *= 2;

            BitmapFactory.Options opt2 = new BitmapFactory.Options();
            opt2.inSampleSize = sample;
            in = ctx.getContentResolver().openInputStream(uri);
            Bitmap src = BitmapFactory.decodeStream(in, null, opt2);
            if (src == null) return false;

            Bitmap square = cropSquare(src);
            if (square != src) src.recycle();

            if (square.getWidth() != ICON_SIZE) {
                Bitmap scaled = Bitmap.createScaledBitmap(square, ICON_SIZE, ICON_SIZE, true);
                if (scaled != square) square.recycle();
                square = scaled;
            }

            File tmp = new File(ctx.getFilesDir(), FILE_NAME + ".tmp");
            out = new FileOutputStream(tmp);
            square.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.flush();
            out.close();
            out = null;
            square.recycle();

            File dst = file(ctx);
            if (dst.exists()) dst.delete();
            return tmp.renameTo(dst);
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
        }
    }

    /** 居中裁成正方形 */
    private static Bitmap cropSquare(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int side = Math.min(w, h);
        return Bitmap.createBitmap(src, (w - side) / 2, (h - side) / 2, side, side);
    }

    /** 删除已保存的自定义图标，并尽力摘掉动态快捷方式 */
    public static void clear(Context ctx) {
        if (Build.VERSION.SDK_INT >= 26) {
            ShortcutManager sm = (ShortcutManager) ctx.getSystemService(Context.SHORTCUT_SERVICE);
            if (sm != null) {
                try {
                    sm.removeDynamicShortcuts(Collections.singletonList(SHORTCUT_ID));
                } catch (Throwable ignored) {
                }
            }
        }
        File f = file(ctx);
        if (f.exists()) f.delete();
    }

    /** 当前设备/启动器是否支持把快捷方式固定到桌面 */
    public static boolean canPinShortcut(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return false;
        ShortcutManager sm = (ShortcutManager) ctx.getSystemService(Context.SHORTCUT_SERVICE);
        return sm != null && sm.isRequestPinShortcutSupported();
    }

    /**
     * 用当前自定义图片把快捷方式固定到桌面。
     * 返回 false 表示启动器不支持固定（此时可提示用户直接从桌面手动添加）。
     */
    public static boolean pinShortcut(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return false;
        if (!hasCustom(ctx)) return false;
        ShortcutManager sm = (ShortcutManager) ctx.getSystemService(Context.SHORTCUT_SERVICE);
        if (sm == null || !sm.isRequestPinShortcutSupported()) return false;

        Bitmap bmp = BitmapFactory.decodeFile(file(ctx).getAbsolutePath());
        if (bmp == null) return false;

        ShortcutInfo si = new ShortcutInfo.Builder(ctx, SHORTCUT_ID)
                .setShortLabel(ctx.getString(R.string.app_name))
                .setLongLabel(ctx.getString(R.string.app_name) + "（自定义图标）")
                .setIcon(Icon.createWithBitmap(bmp))
                .setIntent(new Intent(ctx, MainActivity.class).setAction(Intent.ACTION_MAIN))
                .build();

        try {
            // 先发布为动态快捷方式，再请求固定；已固定过的会同步更新图标
            List<ShortcutInfo> dyn = new ArrayList<>(sm.getDynamicShortcuts());
            for (int i = dyn.size() - 1; i >= 0; i--) {
                if (SHORTCUT_ID.equals(dyn.get(i).getId())) dyn.remove(i);
            }
            dyn.add(si);
            sm.setDynamicShortcuts(dyn);
            sm.updateShortcuts(Collections.singletonList(si));
            return sm.requestPinShortcut(si, null);
        } catch (Throwable t) {
            return false;
        }
    }
}
