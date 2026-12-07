package com.medreminder.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.View;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 应用内壁纸管理。
 *
 * 两套存储：
 *   1. **当前壁纸** `bg_wallpaper.jpg` —— 主界面实际用的那张
 *   2. **预设槽** `wp_preset_<i>.jpg`（共 {@link #PRESET_COUNT} 个）——
 *      用户可以从相册把图存进某个槽、给它改名、之后一键切换
 *
 * 不申请存储权限，走 SAF（系统文件选择器）拿到 Uri 后自行拷贝。
 */
public class WallpaperManager {

    private static final String FILE_NAME = "bg_wallpaper.jpg";
    /** 最大边限制，控制内存占用 */
    private static final int MAX_EDGE = 1600;

    /** 预设槽数量 */
    public static final int PRESET_COUNT = 4;
    private static final String PRESET_PREFIX = "wp_preset_";
    private static final String PREF_NAME = "wallpaper_prefs";
    private static final String[] CN_NUM = {"一", "二", "三", "四", "五", "六"};

    // ─────────────────── 当前壁纸 ───────────────────

    /** 用户当前使用的壁纸文件 */
    private static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    public static boolean hasCustom(Context ctx) {
        File f = file(ctx);
        return f.exists() && f.length() > 0;
    }

    /** 从相册 Uri 导入并压缩保存为当前壁纸 */
    public static boolean importFrom(Context ctx, Uri uri) {
        return importTo(ctx, uri, file(ctx));
    }

    public static void clear(Context ctx) {
        File f = file(ctx);
        if (f.exists()) f.delete();
    }

    /** 取壁纸 Drawable，无自定义壁纸返回 null */
    public static Drawable load(Context ctx) {
        try {
            if (!hasCustom(ctx)) return null;
            Bitmap bmp = BitmapFactory.decodeFile(file(ctx).getAbsolutePath());
            if (bmp == null) return null;
            return new BitmapDrawable(ctx.getResources(), bmp);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 取壁纸 Bitmap 原图，无自定义壁纸返回 null（供液态玻璃采样源使用） */
    public static Bitmap loadBitmap(Context ctx) {
        try {
            if (!hasCustom(ctx)) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file(ctx).getAbsolutePath(), o);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 把壁纸应用到某个 View 作为背景（无自定义壁纸则清空背景） */
    public static void applyTo(View v) {
        if (v == null) return;
        Drawable d = load(v.getContext());
        if (d == null) {
            v.setBackground(null);
            return;
        }
        v.setBackground(d);
    }

    // ─────────────────── 壁纸预设 ───────────────────

    public static File presetFile(Context ctx, int i) {
        return new File(ctx.getFilesDir(), PRESET_PREFIX + i + ".jpg");
    }

    public static boolean hasPreset(Context ctx, int i) {
        File f = presetFile(ctx, i);
        return f.exists() && f.length() > 0;
    }

    /** 预设名称；用户没改过就是「壁纸一 / 壁纸二 …」 */
    public static String presetName(Context ctx, int i) {
        String def = "壁纸" + (i < CN_NUM.length ? CN_NUM[i] : String.valueOf(i + 1));
        return prefs(ctx).getString("name_" + i, def);
    }

    public static void setPresetName(Context ctx, int i, String name) {
        if (name == null || name.trim().isEmpty()) {
            prefs(ctx).edit().remove("name_" + i).apply();
        } else {
            prefs(ctx).edit().putString("name_" + i, name.trim()).apply();
        }
    }

    /** 清空某个预设槽（删图 + 恢复默认名） */
    public static void deletePreset(Context ctx, int i) {
        File f = presetFile(ctx, i);
        if (f.exists()) f.delete();
        prefs(ctx).edit().remove("name_" + i).apply();
    }

    /** 把相册 Uri 存进第 i 个预设槽 */
    public static boolean importPresetFrom(Context ctx, int i, Uri uri) {
        return importTo(ctx, uri, presetFile(ctx, i));
    }

    /** 把第 i 个预设应用为当前壁纸 */
    public static boolean applyPreset(Context ctx, int i) {
        File src = presetFile(ctx, i);
        if (!src.exists() || src.length() == 0) return false;
        try {
            File dst = file(ctx);
            if (dst.exists()) dst.delete();
            copy(src, dst);
            return dst.exists() && dst.length() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 预设缩略图（降采样，供列表显示） */
    public static Bitmap loadPresetThumb(Context ctx, int i) {
        try {
            if (!hasPreset(ctx, i)) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 8;
            return BitmapFactory.decodeFile(presetFile(ctx, i).getAbsolutePath(), o);
        } catch (Throwable t) {
            return null;
        }
    }

    // ─────────────────── 内部 ───────────────────

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    /** 把相册 Uri 解码（按需降采样）、压缩后写入 dst */
    private static boolean importTo(Context ctx, Uri uri, File dst) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return false;

            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, opt);
            in.close();

            int sample = 1;
            int maxSide = Math.max(opt.outWidth, opt.outHeight);
            while (maxSide / sample > MAX_EDGE) sample *= 2;

            BitmapFactory.Options opt2 = new BitmapFactory.Options();
            opt2.inSampleSize = sample;
            in = ctx.getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(in, null, opt2);
            if (bmp == null) return false;

            File tmp = new File(dst.getParentFile(), dst.getName() + ".tmp");
            out = new FileOutputStream(tmp);
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, out);
            out.flush();
            out.close();
            out = null;
            bmp.recycle();

            if (dst.exists()) dst.delete();
            return tmp.renameTo(dst);
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
        }
    }

    private static void copy(File src, File dst) throws Exception {
        InputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } finally {
            try { out.close(); } catch (Throwable ignored) {}
            try { in.close(); } catch (Throwable ignored) {}
        }
    }
}
